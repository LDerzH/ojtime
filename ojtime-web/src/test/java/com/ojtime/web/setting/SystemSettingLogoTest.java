package com.ojtime.web.setting;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemSettingLogoTest {

    @Test
    void defaultsContainLogoKeys() {
        assertTrue(SettingDefaults.DEFAULTS.containsKey("site.logoLight"));
        assertTrue(SettingDefaults.DEFAULTS.containsKey("site.logoDark"));
        assertEquals("", SettingDefaults.DEFAULTS.get("site.logoLight"));
        assertEquals("", SettingDefaults.DEFAULTS.get("site.logoDark"));
    }

    @Test
    void allowsEmptyInternalPathAndHttpUrls() {
        assertEquals("", SystemSettingService.normalizeAndValidateLogoUrl(""));
        assertEquals("", SystemSettingService.normalizeAndValidateLogoUrl("   "));
        assertEquals("/api/files/12", SystemSettingService.normalizeAndValidateLogoUrl(" /api/files/12 "));
        assertEquals("https://example.com/logo.png",
                SystemSettingService.normalizeAndValidateLogoUrl("https://example.com/logo.png"));
        assertEquals("http://example.com/logo.png",
                SystemSettingService.normalizeAndValidateLogoUrl("http://example.com/logo.png"));
    }

    @Test
    void rejectsUnsafeOrProtocolRelativeUrls() {
        assertThrows(IllegalArgumentException.class,
                () -> SystemSettingService.normalizeAndValidateLogoUrl("javascript:alert(1)"));
        assertThrows(IllegalArgumentException.class,
                () -> SystemSettingService.normalizeAndValidateLogoUrl("//evil.com/a.png"));
        assertThrows(IllegalArgumentException.class,
                () -> SystemSettingService.normalizeAndValidateLogoUrl("data:image/png;base64,abc"));
        assertThrows(IllegalArgumentException.class,
                () -> SystemSettingService.normalizeAndValidateLogoUrl("ftp://example.com/logo.png"));
    }
}
