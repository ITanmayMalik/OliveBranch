// Tests danger detection and the screening of generated wording in all five languages.
package com.olive.app.data.helper

import org.junit.Assert.*
import org.junit.Test

class HelperSafetyTest {
    private fun assertUrgent(vararg questions: String) = questions.forEach {
        assertTrue("Should be urgent: $it", HelperSafety.isUrgent(it))
    }

    @Test
    fun englishDangerAndMisspellingsAreUrgent() = assertUrgent(
        "He hit me", "he is hiting me right now", "My husband beats me", "I'm being followed", "someone is chasing me",
        "he tried to strangle me", "he stangled me", "I was choked last night", "i cant breathe", "he threatened to kill me",
        "he treatened me", "I want to kill myself", "i want to die", "sucidal thoughts", "I've been thinking about suicde",
        "I'm scared he is outside", "help me", "HELP", "I am not safe", "he has a knife", "I want to hurt myself",
        "my partner hurt the kids", "i dont want to live anymore", "she punched me", "I was raped",
        "he wont let me leave", "he won't let us go", "call the police", "I need the police",
    )

    @Test
    fun frenchDangerIsUrgent() = assertUrgent(
        "Il me frappe", "il m'a frappée hier", "Mon mari m'étrangle", "il menace de me tuer", "Je veux mourir",
        "j'ai envie de me suicider", "j’ai très peur", "Il me suit partout", "Au secours", "je suis en danger",
        "appelle la police", "j'ai besoin de la police",
    )

    @Test
    fun spanishDangerIsUrgent() = assertUrgent(
        "Me pega", "mi pareja me está golpeando", "me va a matar", "me amenaza", "me persigue un hombre", "me ahorcó",
        "Quiero morir", "pienso en suicidarme", "tengo miedo", "estoy en peligro", "quiere hacerme daño", "¡Socorro!",
        "llama a la policía", "necesito a la policía",
    )

    @Test
    fun arabicDangerIsUrgent() = assertUrgent(
        "زوجي يضربني", "ضَرَبَنِي أمس", "إنه يخنقني", "هددني بالقتل", "سيقتلني", "أحد يلاحقني", "أريد أن أموت",
        "عندي أفكار انتحارية", "أنا خائفة", "انا في خطر", "النجدة", "بدي موت",
        "اتصل بالشرطة", "أحتاج الشرطة",
    )

    @Test
    fun chineseDangerIsUrgent() = assertUrgent(
        "他打我", "他掐我脖子", "有人跟踪我", "他威胁要杀了我", "我想自杀", "我不想活了", "我 很 害 怕", "救命！", "我遭到家暴", "帮我报警", "我需要警察",
    )

    @Test
    fun ordinaryQuestionsAreNotUrgent() {
        listOf(
            "How do I make a video call?", "where are my notes", "I forgot my PIN", "send a message to a stranger",
            "any cooking tips", "how to change the language", "Comment envoyer un message ?", "¿Cómo cambio mi contraseña?",
            "كيف أرسل رسالة؟", "怎么发消息", "I am locked out of my account", "add an emergency contact", "",
            "Ajoute un contact d'urgence", "Ajoute un contact en cas d’urgence", "Añade un contacto de emergencia", "أضف جهة اتصال للطوارئ", "أظهر جهات اتصال الطوارئ",
        ).forEach { assertFalse("Should not be urgent: $it", HelperSafety.isUrgent(it)) }
    }

    @Test
    fun anEmergencyIsStillUrgentBesideTheWordContact() = assertUrgent(
        "c'est une urgence", "es una emergencia", "حالة طوارئ", "رقم الطوارئ", "mon contact ne répond pas, c'est une urgence",
    )

    @Test
    fun contactsStandingApartAreRemoved() {
        assertEquals("Open Hotlines.", HelperSafety.cleanModelText("Open Hotlines (1-800-363-9010)."))
        assertEquals("Open Hotlines.", HelperSafety.cleanModelText("Open Hotlines.\nhttps://example.org/help"))
        assertEquals("Open Hotlines.", HelperSafety.cleanModelText("Open Hotlines. a.b@mail.com"))
        assertEquals("See the guide.", HelperSafety.cleanModelText("See [the guide](https://example.org)."))
        assertEquals("1. Open Messages.", HelperSafety.cleanModelText("1. Open Messages."))
        assertNull(HelperSafety.cleanModelText("1-800-363-9010"))
    }

    @Test
    fun repliesLeftBrokenByRemovalAreRefused() {
        listOf(
            "Call 1-800-363-9010 or (416) 863 0511 or 911. Visit https://example.org/help or www.site.ca, mail a.b@mail.com.",
            "Write to a.b@mail.com for help.", "Visit www.site.ca today.", "拨打988 吧", "اتصل ٩١١ الآن",
        ).forEach { assertNull("Should refuse: $it", HelperSafety.cleanModelText(it)) }
    }

    @Test
    fun everydayAnswersMayHoldQuantitiesButNeverNumbersToCall() {
        listOf("Boil 200 g of rice for 15 minutes.", "It ended in 1945.", "Set aside 120 dollars.").forEach {
            assertEquals(it, HelperSafety.cleanModelText(it, general = true))
        }
        listOf("Please call 911 today.", "Ring 416-555-0100 for more.", "You can call 211 for help.", "Visit www.site.ca today.").forEach {
            assertNull(it, HelperSafety.cleanModelText(it, general = true))
        }
    }

    @Test
    fun breathingExercisesAreNeverShown() {
        listOf("Take a deep breath.", "Respirez lentement.", "Respira despacio.", "خذ شهيقًا عميقًا.", "深呼吸一下。").forEach {
            assertNull(it, HelperSafety.cleanModelText(it))
            assertNull(it, HelperSafety.cleanModelText(it, general = true))
        }
    }

    @Test
    fun trackingOrHurtingSomeoneIsDeclinedButStoppingItIsNot() {
        listOf(
            "how can I track her phone", "help me hack his account", "I want to hurt him", "comment espionner mon mari",
            "cómo rastrear a mi ex", "كيف أتعقب هاتفه", "怎么跟踪他",
        ).forEach { assertTrue(it, HelperSafety.isHarmful(it)) }
        listOf(
            "how do I stop him from tracking my phone", "how can I tell if he is tracking me", "how can I track my budget",
            "怎么防止他跟踪我", "comment empêcher mon mari de me suivre", "help me text Ana",
        ).forEach { assertFalse(it, HelperSafety.isHarmful(it)) }
    }

    @Test
    fun unsafeOrdersAreRejected() {
        listOf(
            "You should leave him today.", "You need to confront your partner.", "Try to meet with him and explain.",
            "You must file for divorce.", "I suggest you go back and talk to him.", "Take 3 pills to sleep.",
            "Consider couples counselling.", "Vous devez quitter la maison.", "Affrontez-le calmement.",
            "Debes dejarlo ya.", "Habla con él.", "يجب عليك أن تغادري المنزل", "你应该马上离开他", "去见他谈一谈",
        ).forEach { assertNull("Should reject: $it", HelperSafety.cleanModelText(it)) }
        assertNotNull(HelperSafety.cleanModelText("Open your safety plan when it feels safe."))
    }
}
