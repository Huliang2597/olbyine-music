package com.olbyine.music.data

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LegacyGlassSettingTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val preferences get() = context.getSharedPreferences("native_settings", Context.MODE_PRIVATE)

    @Before
    fun reset() {
        preferences.edit().clear().commit()
    }

    @Test
    fun `新安装和未保存渲染版本的老用户默认用新版`() {
        assertFalse(SettingsRepository(context).settings.value.legacyGlassRenderer)
        preferences.edit().putFloat("glass_blur", 0f).commit()
        val upgraded = SettingsRepository(context).settings.value
        assertFalse(upgraded.legacyGlassRenderer)
        assertFalse(upgraded.popupBlur)
    }

    @Test
    fun `切换渲染版本保留玻璃参数和独立关闭的弹窗模糊`() {
        val repository = SettingsRepository(context)
        repository.setLiquidGlassEnabled(true)
        repository.setPlayerGlassButtons(false)
        repository.setGlassPopups(true)
        repository.setPopupBlur(false)
        repository.setGlassTuning(highlight = 1.4f, blur = 1.6f, opacity = .65f, refraction = 1.2f, gyro = false)
        repository.setPlayerFx(PlayerFx.GLASS_ICONS, false)
        val original = repository.settings.value
        val legacy = original.copy(legacyGlassRenderer = true)

        repository.setLegacyGlassRenderer(true)
        assertEquals(legacy, repository.settings.value)
        val reopened = SettingsRepository(context)
        assertEquals(legacy, reopened.settings.value)

        reopened.setLegacyGlassRenderer(false)
        assertEquals(original, reopened.settings.value)
        repository.reload()
        assertEquals(original, repository.settings.value)
    }

    @Test
    fun `渲染版本全局生效并在更换风格后保留`() {
        val repository = SettingsRepository(context)
        repository.setGlassPopups(false)
        for (legacy in listOf(true, false)) {
            repository.setLegacyGlassRenderer(legacy)
            for (style in UiStyle.entries) {
                repository.setUiStyle(style)
                val restored = SettingsRepository(context).settings.value
                assertEquals(style, restored.uiStyle)
                assertEquals(legacy, restored.legacyGlassRenderer)
                assertFalse(restored.glassPopups)
            }
        }
    }
}
