package com.nboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorInputPolicyTest {
    @Test
    fun everyPasswordVariationDisablesSensitiveFeatures() {
        val passwordTypes = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        passwordTypes.forEach { inputType ->
            assertTrue(EditorInputPolicy.isPassword(inputType))
            assertFalse(EditorInputPolicy.allowsCorrection(inputType))
            assertFalse(EditorInputPolicy.allowsPrediction(inputType))
            assertFalse(EditorInputPolicy.allowsLearning(inputType, 0))
            assertFalse(EditorInputPolicy.allowsSwipeAndVoice(inputType))
        }
    }

    @Test
    fun privateNormalTextKeepsSuggestionsWithoutLearning() {
        val normal = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
        assertFalse(EditorInputPolicy.isPassword(normal))
        assertTrue(EditorInputPolicy.allowsCorrection(normal))
        assertTrue(EditorInputPolicy.allowsPrediction(normal))
        assertTrue(EditorInputPolicy.allowsSwipeAndVoice(normal))
        assertTrue(EditorInputPolicy.allowsLearning(normal, 0))
        assertFalse(EditorInputPolicy.allowsLearning(normal, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
    }

    @Test
    fun noSuggestionsDisablesCorrectionAndPrediction() {
        val noSuggestions = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertFalse(EditorInputPolicy.allowsCorrection(noSuggestions))
        assertFalse(EditorInputPolicy.allowsPrediction(noSuggestions))
    }

    @Test
    fun addressAndNonTextFieldsAreNotAutocorrected() {
        listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE
        ).forEach { inputType ->
            assertFalse(EditorInputPolicy.allowsCorrection(inputType))
        }
    }

    @Test
    fun numberPhoneAndDateFieldsOpenOnDigitsButTextFieldsDoNot() {
        listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).forEach {
            assertTrue(EditorInputPolicy.prefersNumberPad(it))
        }
        listOf(InputType.TYPE_CLASS_TEXT, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            0).forEach { assertFalse(EditorInputPolicy.prefersNumberPad(it)) }
    }
}
