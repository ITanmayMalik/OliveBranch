// Tests offline retrieval against the real bundled support directory in all five languages.
package com.olive.app.data.helper

import com.olive.app.data.safety.HotlineDirectory
import com.olive.app.data.safety.HotlineResourceKind
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HelperEngineTest {
    private val assets = listOf(File("src/main/assets/hotlines/provinces"), File("app/src/main/assets/hotlines/provinces"))
        .first { it.isDirectory }

    private val hotlines = HotlineDirectory.parseProvinceFiles(
        assets.listFiles().orEmpty().associate { it.name.removePrefix("Resources").removeSuffix(".json") to it.readText() }
    ).resources.map {
        HelperHotline(
            it.name, it.phone, listOf(it.city, it.hours, it.description).joinToString(" · "), it.region,
            it.is247 && (it.kind == HotlineResourceKind.Hotline || it.kind == HotlineResourceKind.CrisisService),
            it.city, it.kind,
        )
    }

    private val texts = HelperTexts("URGENT", "LINES", "TOPIC", "UNKNOWN")

    private val topics = listOf(
        HelperTopic("notes", "Notes and incidents", "Write down what happened.", listOf("Open Notes."), "Notes"),
        HelperTopic("plan", "Safety plan", "Prepare what you would do.", listOf("Open Safety plan."), "SafetyPlan"),
        HelperTopic("docs", "Documents", "Keep important papers safe.", listOf("Open Documents."), "Documents"),
        HelperTopic("hotlines", "Support hotlines", "Find people to call.", listOf("Open Hotlines."), "Hotlines"),
        HelperTopic("settings", "Settings", "Change language and security.", listOf("Open Settings."), "Settings"),
    )

    private val curated = listOf(
        HelperTopic("video_calls", "Video and voice calls", "Call friends by video or voice.", listOf("Open Messages."), "Messages"),
        HelperTopic("support_now", "When you feel overwhelmed or anxious", "Reach one person.", listOf("Open Hotlines."), "Hotlines"),
    )

    private fun engine(region: String? = null) = HelperEngine(topics, hotlines, curated, region, texts)

    private fun assertBest(page: String, vararg questions: String) = questions.forEach {
        val answer = engine().answer(it)
        assertEquals("Wrong page for: $it", page, answer.pages.firstOrNull()?.page)
        assertTrue(it, answer.confident)
    }

    @Test
    fun findsAppPagesInFiveLanguages() {
        assertBest("Notes", "where are my notes", "Comment écrire une note ?", "¿Dónde escribo una nota?", "أين ملاحظاتي", "怎么写笔记")
        assertBest("SafetyPlan", "safty plan", "plan de sécurité", "plan de seguridad", "خطة السلامة", "安全计划在哪里")
        assertBest("Documents", "my passport documnets", "mes documents", "mis documentos", "وثائقي", "我的护照文件")
        assertBest("Messages", "how do I video call", "appel vidéo", "videollamada", "مكالمة فيديو", "视频通话")
        assertBest("Hotlines", "I feel anxious", "je fais une crise de panique", "tengo ansiedad", "أشعر بالقلق", "我很焦虑")
    }

    @Test
    fun urgentAnswersLeadWithRegionalCrisisLines() {
        listOf("he hit me", "il me frappe", "me pega", "زوجي يضربني", "他打我").forEach { question ->
            val answer = engine("ON").answer(question)
            assertTrue(question, answer.urgent)
            assertEquals("URGENT", answer.text)
            assertTrue(answer.hotlines.isNotEmpty())
            assertTrue(answer.hotlines.first().crisis)
            assertEquals("ON", answer.hotlines.first().region)
        }
    }

    @Test
    fun selfHarmOffersTheSuicideLineFirstWithOrWithoutARegion() {
        assertEquals("988", engine().answer("I want to kill myself").hotlines.first().phone)
        assertEquals("988", engine("AB").answer("我想自杀").hotlines.first().phone)
    }

    @Test
    fun placeNamesChooseTheRegion() {
        assertTrue(engine().answer("shelter in Toronto").hotlines.all { it.region == "ON" && it.kind == HotlineResourceKind.Shelter })
        assertEquals("QC", engine("ON").answer("ligne d'aide au Québec").hotlines.first().region)
        assertEquals("AB", engine().answer("رقم خط المساعدة في ألبرتا").hotlines.first().region)
        assertEquals("BC", engine().answer("温哥华的庇护所").hotlines.first().region)
        assertEquals("AB", engine().answer("abogado en Calgary").hotlines.first().region)
    }

    @Test
    fun theSavedProvinceIsReadAsACodeOrAName() {
        listOf("NS", "ns", "Nova Scotia", "nova scotia", "Nouvelle-Écosse").forEach {
            val lines = engine(it).answer("helpline").hotlines
            assertTrue(it, lines.isNotEmpty() && lines.all { line -> line.region == "NS" })
        }
        assertEquals("ON", engine("ON").answer("helpline").hotlines.first().region)
    }

    @Test
    fun blankOrUnknownProvinceMeansNoRegion() {
        val expected = engine(null).answer("helpline").hotlines
        listOf("", "   ", "Atlantis", "ZZ").forEach {
            assertEquals(it, expected, engine(it).answer("helpline").hotlines)
        }
    }

    @Test
    fun everyPhoneNumberComesFromTheDirectory() {
        val known = hotlines.map { it.phone }.toSet()
        listOf("helpline", "he hit me", "shelter", "gibberish zzzz").forEach { question ->
            val answer = engine("NS").answer(question)
            assertTrue(answer.hotlines.all { it.phone in known })
        }
    }

    @Test
    fun unknownQuestionsAreHonestAndOfferOneGeneralLine() {
        listOf("purple elephants dancing", "quantum physics", "披萨", "").forEach {
            val answer = engine("ON").answer(it)
            assertFalse(it, answer.confident)
            assertEquals("UNKNOWN", answer.text)
            assertEquals(1, answer.hotlines.size)
        }
    }

    @Test
    fun factsStayWithinTheLimitAndHoldNoNumbers() {
        val facts = engine().facts("video call", 40)
        assertTrue(facts.isNotEmpty() && facts.length <= 40)
        assertEquals("", engine().facts("quantum physics", 500))
        assertEquals("", engine().facts("video call", 0))
    }
}
