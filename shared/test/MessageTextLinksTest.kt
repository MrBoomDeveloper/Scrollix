package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import kotlin.test.Test
import kotlin.test.assertEquals

class MessageTextLinksTest {
    private fun links(text: String): List<String> {
        val annotated = buildAnnotatedString { appendTextWithLinks(text) }

        return annotated.getLinkAnnotations(0, annotated.length).mapNotNull { range ->
            when (val link = range.item) {
                is LinkAnnotation.Url -> link.url
                is LinkAnnotation.Clickable -> link.tag
                else -> null
            }
        }
    }

    @Test
    fun aBareDomainBecomesALink() {
        // A VK link is routed through the app so its provider can open the
        // profile; the browser is only the fallback when it cannot.
        assertEquals(listOf("deep-link:https://vk.com"), links("пишите на vk.com"))
    }

    @Test
    fun aPlainWebLinkStaysAnExternalLink() {
        assertEquals(listOf("https://example.com"), links("https://example.com"))
    }

    @Test
    fun aBareDomainKeepsItsPath() {
        assertEquals(
            listOf("https://youtube.com/watch?v=123"),
            links("смотри youtube.com/watch?v=123 и всё")
        )
    }

    @Test
    fun aWwwAddressBecomesALink() {
        assertEquals(listOf("https://www.example.com"), links("www.example.com"))
    }

    @Test
    fun anExplicitAddressStillBecomesALink() {
        assertEquals(listOf("deep-link:https://vk.com/feed"), links("https://vk.com/feed"))
    }

    @Test
    fun aFileNameIsNotADomain() {
        assertEquals(emptyList(), links("открой MessageTextLinks.kt и посмотри"))
    }

    @Test
    fun anEmailAddressIsNotADomain() {
        assertEquals(emptyList(), links("почта user@example.com"))
    }

    @Test
    fun trailingPunctuationIsNotPartOfTheLink() {
        assertEquals(
            listOf("https://example.com"),
            links("сайт https://example.com.")
        )
    }

    @Test
    fun aDomainInBracketsKeepsTheBracketOut() {
        assertEquals(
            listOf("https://youtu.be/abc"),
            links("(see youtu.be/abc)")
        )
    }

    @Test
    fun twoDomainsAreBothLinked() {
        assertEquals(
            listOf("https://youtube.com", "https://github.com"),
            links("youtube.com и github.com")
        )
    }
}
