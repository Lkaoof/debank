package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PyUrlJsonTest {
    @Test
    fun quoteEdgeCases() {
        assertThat(PyUrl.quote("hello world")).isEqualTo("hello%20world")
        assertThat(PyUrl.quote("Привет мир"))
            .isEqualTo("%D0%9F%D1%80%D0%B8%D0%B2%D0%B5%D1%82%20%D0%BC%D0%B8%D1%80")
        assertThat(PyUrl.quote("a/b:c,d%e=f")).isEqualTo("a/b%3Ac%2Cd%25e%3Df")
        assertThat(PyUrl.quote("a/b:c,d%e=f", safe = "%/,:"))
            .isEqualTo("a/b:c,d%e%3Df")
        assertThat(PyUrl.quote("x y+z")).isEqualTo("x%20y%2Bz")
        assertThat(PyUrl.quote("100%")).isEqualTo("100%25")
    }

    @Test
    fun quotePlusEdgeCases() {
        assertThat(PyUrl.quotePlus("hello world")).isEqualTo("hello+world")
        assertThat(PyUrl.quotePlus("Привет мир"))
            .isEqualTo("%D0%9F%D1%80%D0%B8%D0%B2%D0%B5%D1%82+%D0%BC%D0%B8%D1%80")
        assertThat(PyUrl.quotePlus("a/b:c,d%e=f")).isEqualTo("a%2Fb%3Ac%2Cd%25e%3Df")
        assertThat(PyUrl.quotePlus("a/b:c,d%e=f", safe = "%/,:"))
            .isEqualTo("a/b:c,d%e%3Df")
        assertThat(PyUrl.quotePlus("x y+z")).isEqualTo("x+y%2Bz")
    }

    @Test
    fun encodeQueryPreservesOrderAndPythonEncoding() {
        val params = linkedMapOf(
            "a" to "x y/z",
            "b" to "Привет",
            "c" to "привет мир",
            "d" to "%/,:",
            "e" to "a+b",
            "f" to "k=v",
        )
        assertThat(PyUrl.encodeQuery(params)).isEqualTo(
            "a=x+y%2Fz&b=%D0%9F%D1%80%D0%B8%D0%B2%D0%B5%D1%82" +
                "&c=%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82+%D0%BC%D0%B8%D1%80" +
                "&d=%25%2F%2C%3A&e=a%2Bb&f=k%3Dv"
        )
        assertThat(PyUrl.encodeQuery(params, safe = "%/,:")).isEqualTo(
            "a=x+y/z&b=%D0%9F%D1%80%D0%B8%D0%B2%D0%B5%D1%82" +
                "&c=%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82+%D0%BC%D0%B8%D1%80" +
                "&d=%/,:&e=a%2Bb&f=k%3Dv"
        )
    }

    @Test
    fun dumpsUsesPythonDefaultSeparatorsAndUnicode() {
        val value = linkedMapOf<String, Any?>(
            "a" to "Привет \"x\"",
            "b" to listOf(1, 2.5, true, null),
            "c" to linkedMapOf("x" to "a/b\n\t"),
        )
        assertThat(PyJson.dumps(value))
            .isEqualTo("{\"a\": \"Привет \\\"x\\\"\", \"b\": [1, 2.5, true, null], \"c\": {\"x\": \"a/b\\n\\t\"}}")
    }

    @Test
    fun dumpsEdgeValuesMatchesPython() {
        val value = linkedMapOf<String, Any?>(
            "url" to "a/b:c,d%e=f",
            "cyr" to "Привет мир",
            "empty" to "",
            "n" to 1000,
            "f" to 1000.0,
            "float" to 1234.56,
            "neg" to -0.0,
            "sci" to 1e20,
        )
        assertThat(PyJson.dumps(value)).isEqualTo(
            "{\"url\": \"a/b:c,d%e=f\", \"cyr\": \"Привет мир\", \"empty\": \"\", " +
                "\"n\": 1000, \"f\": 1000.0, \"float\": 1234.56, \"neg\": -0.0, \"sci\": 1e+20}"
        )
    }

    @Test
    fun dumpsEscapesControlCharactersLikePython() {
        assertThat(PyJson.dumps("a\u0000b\u001fc\bd\u000Ce"))
            .isEqualTo("\"a\\u0000b\\u001fc\\bd\\fe\"")
        assertThat(PyJson.dumps("quote \" backslash \\ slash /"))
            .isEqualTo("\"quote \\\" backslash \\\\ slash /\"")
    }
}
