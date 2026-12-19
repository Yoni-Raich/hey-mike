package dev.androidagent.app.ui

import android.app.Application
import android.text.Spanned
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [35], application = Application::class, manifest = Config.NONE)
class ChatMarkdownTest {
    @Test fun reusingParserKeepsTableCodeAndLinkSpansLocalToEachView() {
        val app = RuntimeEnvironment.getApplication()
        val renderer = chatMarkdown(app, 0xff123456.toInt(), 1f)
        val table = "| A | B |\n| --- | --- |\n| one | two |"
        val first = TextView(app)
        val second = TextView(app)
        renderer.setMarkdown(first, table)
        fun spans(view: TextView): List<Any> {
            val text = view.text as Spanned
            return text.getSpans(0, text.length, Any::class.java).toList()
        }
        val original = spans(first)
        assertTrue(original.any { it.javaClass.simpleName.contains("TableRow") })
        for (source in listOf("```kotlin\nval n = 1\n```", "[link](https://example.org)", table)) {
            renderer.setMarkdown(second, source)
            assertEquals(renderer.toMarkdown(source).toString(), second.text.toString())
            assertTrue(spans(second).none { span -> original.any { it === span } })
            assertEquals(original, spans(first))
        }
    }
}
