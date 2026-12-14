package com.olbyine.music.playback.usb

/** 常见 USB 音频厂商 / 芯片的 VID 对照，设备不报名字时用来兜底显示。 */
internal object UsbVendors {
    private val vendors = mapOf(
        0x05AC to "Apple", 0x18D1 to "Google", 0x04E8 to "Samsung", 0x2717 to "小米", 0x12D1 to "华为",
        0x2A70 to "OnePlus", 0x22D9 to "OPPO", 0x2D95 to "vivo", 0x0BDA to "Realtek", 0x0D8C to "C-Media",
        0x20B1 to "XMOS", 0x262A to "Savitech", 0x2522 to "LH Labs", 0x3302 to "Hidizs", 0x2FC6 to "Comtrue",
        0x152A to "Thesycon", 0x0A12 to "Qualcomm CSR", 0x1852 to "FiiO", 0x2972 to "FiiO", 0x1C6C to "Cirrus Logic",
        0x0A6B to "Cirrus Logic", 0x2B89 to "iFi", 0x3542 to "Moondrop", 0x35D8 to "Moondrop", 0x0499 to "Yamaha",
        0x1397 to "Behringer", 0x0763 to "M-Audio", 0x1235 to "Focusrite", 0x0582 to "Roland", 0x2188 to "Topping",
        0x262C to "Shanling", 0x0E6A to "Megawin", 0x31B2 to "KTMicro", 0x0D8D to "ESS", 0x046D to "Logitech",
        0x1395 to "Sennheiser", 0x047F to "Plantronics", 0x0B05 to "ASUS", 0x1532 to "Razer", 0x054C to "Sony",
    )
    private val chips = mapOf(
        0x0BDA to "Realtek ALC 系列", 0x0D8C to "C-Media CM 系列", 0x20B1 to "XMOS xCORE", 0x262A to "Savitech SA 系列",
        0x2FC6 to "Comtrue CT 系列", 0x152A to "Thesycon USB 驱动方案", 0x1C6C to "Cirrus Logic CS43131 等", 0x0A6B to "Cirrus Logic",
        0x31B2 to "KTMicro KT 系列", 0x0D8D to "ESS Sabre",
    )

    fun name(vid: Int): String? = vendors[vid]
    fun chip(vid: Int): String? = chips[vid]
}
