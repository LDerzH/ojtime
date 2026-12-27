package com.ojtime.web.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccountValidatorCultureClassTest {

    @Test
    void normalizesNullBlankAndWhitespace() {
        assertNull(AccountValidator.normalizeCultureClass(null));
        assertNull(AccountValidator.normalizeCultureClass(""));
        assertNull(AccountValidator.normalizeCultureClass("   \u3000 "));
        assertEquals("高一3班", AccountValidator.normalizeCultureClass("  高一3班  "));
    }

    @Test
    void enforcesMaxLengthAndNoControlCharacters() {
        String exactly32 = "班".repeat(AccountValidator.CULTURE_CLASS_MAX);
        assertEquals(exactly32, AccountValidator.normalizeCultureClass(exactly32));

        String tooLong = "班".repeat(AccountValidator.CULTURE_CLASS_MAX + 1);
        assertThrows(IllegalArgumentException.class, () -> AccountValidator.normalizeCultureClass(tooLong));
        assertThrows(IllegalArgumentException.class, () -> AccountValidator.normalizeCultureClass("高一\n3班"));
        assertThrows(IllegalArgumentException.class, () -> AccountValidator.normalizeCultureClass("高一\u00003班"));
    }
}
