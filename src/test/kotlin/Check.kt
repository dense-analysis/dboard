// SPDX-License-Identifier: GPL-3.0-only
import org.dboard.Links

class LinkRegressionTest {
    @org.junit.Test fun existingCases() {
    val cases = mapOf(
        "(https://youtu.be/a?si=x)." to "(https://youtu.be/a).",
        "https://youtube.com/watch?v=a&si=b&t=2&list=c#d" to
            "https://youtube.com/watch?v=a&t=2&list=c#d",
        "https://x.com/a/status/1?s=2&t=a" to "https://x.com/a/status/1",
        "https://instagram.com/reel/a?igsh=x\nhttps://facebook.com/?fbclid=x" to
            "https://instagram.com/reel/a\nhttps://facebook.com/",
        "https://a.org/é?q=%20&utm_source=x&q=y" to "https://a.org/é?q=%20&q=y"
    )
    cases.forEach { (raw, expected) ->
        check(Links.clean(raw) == expected)
        check(Links.clean(expected) == expected)
    }
    listOf("fakeyoutu.be/a?si=x", "x.com/search?t=x", "a.org/?sig=x&gclid=a",
        "a.org/reset?utm_source=a", "a.org/%zz?gclid=a").forEach {
        check(Links.clean("https://$it") == "https://$it")
    }
}
}
