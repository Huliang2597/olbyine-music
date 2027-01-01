package com.olbyine.music.data

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PopupBlurSettingTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun stored(blur: Float) =
        context.getSharedPreferences("native_settings", Context.MODE_PRIVATE).edit().clear().putFloat("glass_blur", blur).commit()

    @Test
    fun `以前关掉的弹窗模糊仍是关，其他玻璃恢复模糊`() {
        stored(0f)
        val repository = SettingsRepository(context)
        assertFalse(repository.settings.value.popupBlur)
        assertEquals(1f, repository.settings.value.glassBlur, 0f)
        // 存过一次别的设置之后也不能变回去
        repository.setGlassPopups(false)
        val again = SettingsRepository(context).settings.value
        assertFalse(again.popupBlur)
        assertEquals(1f, again.glassBlur, 0f)
    }

    @Test
    fun `开关弹窗模糊不动调好的模糊强度`() {
        stored(1.6f)
        val repository = SettingsRepository(context)
        assertTrue(repository.settings.value.popupBlur)
        repository.setPopupBlur(false)
        assertEquals(1.6f, SettingsRepository(context).settings.value.glassBlur, 0f)
        assertFalse(SettingsRepository(context).settings.value.popupBlur)
        repository.setPopupBlur(true)
        assertTrue(SettingsRepository(context).settings.value.popupBlur)
    }
}
