#ifndef OLBYINE_USB_DIAGNOSTICS_H
#define OLBYINE_USB_DIAGNOSTICS_H

#include <errno.h>
#include <stdatomic.h>

#define USB_DIAG_VALUES 40
#define USB_DIAG_ERROR_CAPACITY 16
#define USB_DIAG_KEY_CAPACITY 64
#define USB_DIAG_ERROR_FIELDS 5
#define USB_DIAG_HAS_ERRORS 1
#define USB_DIAG_HAS_COMPLETION 1
#define USB_DIAG_HAS_JNI 1

typedef struct {
    atomic_uint generation;
    atomic_int writers;
    atomic_flag control_lock;
    atomic_flag error_lock;
    _Atomic long long values[USB_DIAG_VALUES];
    long long errors[USB_DIAG_ERROR_CAPACITY][USB_DIAG_ERROR_FIELDS];
    int keys[USB_DIAG_KEY_CAPACITY][3];
    int error_head;
    int error_count;
    int key_count;
    _Atomic long long feedback_valid_ms;
    _Atomic long long feedback_seen_ms;
} usb_diag_t;

static inline void usb_diag_reset(usb_diag_t *d) {
    for (int i = 0; i < USB_DIAG_VALUES; i++) atomic_store(&d->values[i], 0);
    atomic_store(&d->values[0], 1);
    d->error_head = 0;
    d->error_count = 0;
    d->key_count = 0;
    atomic_store(&d->feedback_valid_ms, -1);
    atomic_store(&d->feedback_seen_ms, -1);
}

static inline void usb_diag_init(usb_diag_t *d) {
    atomic_init(&d->generation, 0);
    atomic_init(&d->writers, 0);
    atomic_flag_clear(&d->control_lock);
    atomic_flag_clear(&d->error_lock);
    for (int i = 0; i < USB_DIAG_VALUES; i++) atomic_init(&d->values[i], 0);
    atomic_init(&d->feedback_valid_ms, -1);
    atomic_init(&d->feedback_seen_ms, -1);
    usb_diag_reset(d);
}

static inline int usb_diag_enabled(usb_diag_t *d) {
    return (int)(atomic_load_explicit(&d->generation, memory_order_acquire) & 1u);
}

static inline int usb_diag_begin(usb_diag_t *d) {
    unsigned int generation = atomic_load_explicit(&d->generation, memory_order_seq_cst);
    if (!(generation & 1u)) return 0;
    atomic_fetch_add_explicit(&d->writers, 1, memory_order_seq_cst);
    if (atomic_load_explicit(&d->generation, memory_order_seq_cst) != generation) {
        atomic_fetch_sub_explicit(&d->writers, 1, memory_order_seq_cst);
        return 0;
    }
    return 1;
}

static inline void usb_diag_end(usb_diag_t *d) {
    atomic_fetch_sub_explicit(&d->writers, 1, memory_order_seq_cst);
}

static inline void usb_diag_set_enabled(usb_diag_t *d, int enabled) {
    while (atomic_flag_test_and_set_explicit(&d->control_lock, memory_order_acquire)) {}
    unsigned int generation = atomic_load_explicit(&d->generation, memory_order_seq_cst);
    if ((enabled != 0) != ((generation & 1u) != 0)) {
        if (generation & 1u) atomic_store_explicit(&d->generation, ++generation, memory_order_seq_cst);
        while (atomic_load_explicit(&d->writers, memory_order_seq_cst) != 0) {}
        if (enabled) {
            while (atomic_flag_test_and_set_explicit(&d->error_lock, memory_order_acquire)) {}
            usb_diag_reset(d);
            atomic_flag_clear_explicit(&d->error_lock, memory_order_release);
            atomic_store_explicit(&d->generation, generation + 1u, memory_order_seq_cst);
        }
    }
    atomic_flag_clear_explicit(&d->control_lock, memory_order_release);
}

static inline void usb_diag_error(usb_diag_t *d, long long now, int operation, int endpoint, int status, long long detail) {
    atomic_store(&d->values[32], status < 0 ? -(long long)status : 0);
    atomic_store(&d->values[33], endpoint);
    atomic_store(&d->values[34], operation);
    atomic_store(&d->values[35], status);
    if (atomic_flag_test_and_set_explicit(&d->error_lock, memory_order_acquire)) {
        atomic_fetch_add(&d->values[36], 1);
        return;
    }
    int known = 0;
    for (int i = 0; i < d->key_count; i++) {
        if (d->keys[i][0] == operation && d->keys[i][1] == endpoint && d->keys[i][2] == status) {
            known = 1;
            break;
        }
    }
    if (known || d->key_count == USB_DIAG_KEY_CAPACITY) {
        atomic_fetch_add(&d->values[36], 1);
    } else {
        int key = d->key_count++;
        d->keys[key][0] = operation;
        d->keys[key][1] = endpoint;
        d->keys[key][2] = status;
        if (d->error_count == USB_DIAG_ERROR_CAPACITY) {
            atomic_fetch_add(&d->values[36], 1);
        } else {
            int index = (d->error_head + d->error_count++) % USB_DIAG_ERROR_CAPACITY;
            d->errors[index][0] = now;
            d->errors[index][1] = operation;
            d->errors[index][2] = endpoint;
            d->errors[index][3] = status;
            d->errors[index][4] = detail;
        }
    }
    atomic_flag_clear_explicit(&d->error_lock, memory_order_release);
}

static inline void usb_diag_submit(usb_diag_t *d, int feedback, int endpoint, int status, int requested, long long now) {
    if (!usb_diag_begin(d)) return;
    if (status == 0) {
        atomic_fetch_add(&d->values[feedback ? 10 : 1], 1);
        if (!feedback) atomic_fetch_add(&d->values[4], requested);
    } else {
        atomic_fetch_add(&d->values[8], 1);
        usb_diag_error(d, now, feedback ? 5 : 1, endpoint, status, requested);
    }
    usb_diag_end(d);
}

static inline void usb_diag_data_complete(usb_diag_t *d, int endpoint, int status, int requested, long long now) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[2], 1);
    if (status != 0) {
        atomic_fetch_add(&d->values[7], 1);
        usb_diag_error(d, now, 3, endpoint, status, requested);
    }
    usb_diag_end(d);
}

static inline void usb_diag_data_packet(usb_diag_t *d, int endpoint, int status, unsigned int requested, unsigned int actual, long long now) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[3], 1);
    atomic_fetch_add(&d->values[5], actual);
    if (status != 0 || actual != requested) {
        atomic_fetch_add(&d->values[6], 1);
        long long detail = (long long)(((unsigned long long)requested << 32) | actual);
        usb_diag_error(d, now, 4, endpoint, status, detail);
    }
    usb_diag_end(d);
}

static inline void usb_diag_reap_error(usb_diag_t *d, int status, long long now) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[9], 1);
    usb_diag_error(d, now, 2, 0, status, 0);
    usb_diag_end(d);
}

static inline void usb_diag_feedback_complete(usb_diag_t *d, int endpoint, int status, int packet_status, int requested, int length, long long now, unsigned int raw) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[11], 1);
    atomic_store(&d->values[16], raw);
    atomic_store(&d->values[17], length);
    atomic_store(&d->values[18], 0);
    atomic_store(&d->feedback_seen_ms, now);
    if (status != 0 || packet_status != 0) atomic_fetch_add(&d->values[12], 1);
    if (status != 0) usb_diag_error(d, now, 6, endpoint, status, requested);
    if (packet_status != 0) usb_diag_error(d, now, 6, endpoint, packet_status, requested);
    usb_diag_end(d);
}

static inline void usb_diag_feedback_value(usb_diag_t *d, int endpoint, unsigned int raw, int length, int accepted, long long rate, long long now) {
    if (!usb_diag_begin(d)) return;
    atomic_store(&d->values[16], raw);
    atomic_store(&d->values[17], length);
    atomic_store(&d->values[18], rate);
    int bad_length = length < 3 || length > 4;
    if (bad_length) {
        atomic_fetch_add(&d->values[14], 1);
        usb_diag_error(d, now, 7, endpoint, -EMSGSIZE, length);
    }
    if (accepted) {
        atomic_fetch_add(&d->values[13], 1);
        atomic_store(&d->feedback_valid_ms, now);
    } else if (!bad_length) {
        atomic_fetch_add(&d->values[15], 1);
        usb_diag_error(d, now, 8, endpoint, -ERANGE, length);
    }
    usb_diag_end(d);
}

static inline void usb_diag_fill(usb_diag_t *d, int frames, int copied, int paused) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[22], copied);
    atomic_fetch_add(&d->values[paused ? 24 : 23], frames - copied);
    if (!paused && copied < frames) atomic_fetch_add(&d->values[25], 1);
    usb_diag_end(d);
}

static inline void usb_diag_write(usb_diag_t *d, long long input, long long output) {
    if (!usb_diag_begin(d)) return;
    atomic_fetch_add(&d->values[20], input);
    atomic_fetch_add(&d->values[21], output);
    usb_diag_end(d);
}

static inline void usb_diag_snapshot(usb_diag_t *d, long long now, long long out[USB_DIAG_VALUES]) {
    for (int i = 0; i < USB_DIAG_VALUES; i++) out[i] = atomic_load(&d->values[i]);
    out[0] = 1;
    out[39] = 0;
    long long valid_ms = atomic_load(&d->feedback_valid_ms);
    long long seen_ms = atomic_load(&d->feedback_seen_ms);
    out[19] = valid_ms < 0 ? -1 : (now >= valid_ms ? now - valid_ms : 0);
    out[38] = seen_ms < 0 ? -1 : (now >= seen_ms ? now - seen_ms : 0);
}

static inline int usb_diag_copy_errors(usb_diag_t *d, long long *out, int capacity) {
    int count = d->error_count < capacity ? d->error_count : capacity;
    if (count < 0) count = 0;
    for (int i = 0; i < count; i++) {
        int index = (d->error_head + i) % USB_DIAG_ERROR_CAPACITY;
        for (int j = 0; j < USB_DIAG_ERROR_FIELDS; j++) out[i * USB_DIAG_ERROR_FIELDS + j] = d->errors[index][j];
    }
    return count;
}

static inline void usb_diag_consume_errors(usb_diag_t *d, int count) {
    d->error_head = (d->error_head + count) % USB_DIAG_ERROR_CAPACITY;
    d->error_count -= count;
}

static inline int usb_diag_drain(usb_diag_t *d, long long *out, int capacity) {
    while (atomic_flag_test_and_set_explicit(&d->error_lock, memory_order_acquire)) {}
    int count = usb_diag_copy_errors(d, out, capacity);
    usb_diag_consume_errors(d, count);
    atomic_flag_clear_explicit(&d->error_lock, memory_order_release);
    return count;
}

#endif
