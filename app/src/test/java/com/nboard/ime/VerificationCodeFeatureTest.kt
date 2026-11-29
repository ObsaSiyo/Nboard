package com.nboard.ime

import org.junit.Assert.*
import org.junit.Test

class VerificationCodeFeatureTest {
    private val editor = FeatureEditorSnapshot(7, "", "", "")

    @Test fun preservesLeadingZeroesAndNormalizesGroupedCodes() {
        assertEquals(listOf("001234"), extractVerificationCodes("Your verification code is: 001 234. Expires in 10 minutes."))
        assertEquals(listOf("12345678"), extractVerificationCodes("Code: 1234-5678"))
        assertEquals(listOf("0042"), extractVerificationCodes("0042"))
        assertEquals(listOf("123456"), extractVerificationCodes("Votre code de vérification est 123456."))
    }

    @Test fun doesNotOfferDatesPhonesOrUnlabelledNumbersFromMessages() {
        assertTrue(extractVerificationCodes("Appointment 2026-07-12. Call 12345678.").isEmpty())
        assertTrue(extractVerificationCodes("Verification code expires on 2026-07-12.").isEmpty())
        assertTrue(extractVerificationCodes("Code: 2026-07-12").isEmpty())
        assertTrue(extractVerificationCodes("Security code: 1234567890").isEmpty())
    }

    @Test fun clipboardChipOffersOnlyASingleLabelledCodeFromAMessage() {
        assertEquals("482913", clipboardVerificationCode("Your verification code is 482913. Do not share it."))
        assertNull(clipboardVerificationCode("482913"))
        assertNull(clipboardVerificationCode("Meet at 2026-07-12 in room 4821"))
        assertNull(clipboardVerificationCode("Code: 111111 or code: 222222"))
    }

    @Test fun ignoresLateClipboardAfterUserEditsSource() {
        val pending = reduceVerificationCode(VerificationCodeState(editor), VerificationCodeAction.Paste).state
        val edited = reduceVerificationCode(pending, VerificationCodeAction.Edit("Code: 654321")).state
        val late = reduceVerificationCode(edited, VerificationCodeAction.Pasted(pending.request, "Code: 123456")).state
        assertEquals(listOf("654321"), late.codes)
    }

    @Test fun neverReadsClipboardUntilRequestedAndNeverInsertsUnlistedCode() {
        val initial = VerificationCodeState(editor)
        assertTrue(reduceVerificationCode(initial, VerificationCodeAction.Edit("Code: 123456")).effects.isEmpty())
        assertTrue(reduceVerificationCode(initial, VerificationCodeAction.Choose("123456")).effects.isEmpty())
        val displayed = reduceVerificationCode(initial, VerificationCodeAction.Edit("Code: 123456")).state
        val effect = reduceVerificationCode(displayed, VerificationCodeAction.Choose("123456")).effects.single()
        assertEquals(VerificationCodeEffect.Insert(editor, "123456"), effect)
        val inserted = reduceVerificationCode(displayed, VerificationCodeAction.Inserted(true)).state
        assertTrue(inserted.source.isEmpty())
        assertTrue(inserted.codes.isEmpty())
    }
}
