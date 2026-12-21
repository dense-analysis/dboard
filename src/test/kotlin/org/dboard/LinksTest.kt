// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.clipboard.TrackingRules
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LinksTest {
    private fun clean(input: String, expected: String = input) {
        val actual = Links.clean(input)
        assertEquals(input, expected, actual)
        assertEquals("Idempotence of $input", actual, Links.clean(actual))
    }

    @Test fun genericNamesAndRawBytes() {
        val names = setOf(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
            "utm_source_platform", "utm_creative_format", "utm_marketing_tactic", "fbclid", "gclid",
            "dclid", "gbraid", "wbraid", "msclkid", "mc_cid", "mc_eid", "_hsenc", "_hsmi",
            "ttclid", "twclid", "sccid",
        )
        assertEquals(names, TrackingRules.generic)
        for (name in names) {
            val url = "HTtPs://A.org:443/ë/%2F?Q=Red+Fox&$name=xy&x=100%25&q=🦊&z=&${name.uppercase()}=1#top"
            clean(url, "HTtPs://A.org:443/ë/%2F?Q=Red+Fox&x=100%25&q=🦊&z=#top")
        }
        clean("https://bücher.de/場所?q=%20&%75tm%5Fsource=x#行", "https://bücher.de/場所?q=%20#行")
        clean("https://a.org/?q=a%26utm_source%3Dme&UTM_medium=c", "https://a.org/?q=a%26utm_source%3Dme")
        clean("https://example.org/?id=9&q=term&v=2&s=photo&t=120&ref=z&source=app&utm_term=x",
            "https://example.org/?id=9&q=term&v=2&s=photo&t=120&ref=z&source=app")
        clean("https://a.org/?s&t=&utm_id=x&u=2&u=2#?utm_content=x", "https://a.org/?s&t=&u=2&u=2#?utm_content=x")
        clean("https://a.org/?utm_custom=keep&ab=9")
        clean("https://a.org/?gclid=y&dclid=z#top", "https://a.org/#top")
    }

    @Test fun youtube() {
        clean("https://youtu.be/abc123?si=trackingcode", "https://youtu.be/abc123")
        for (site in listOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")) {
            val url = "https://$site/watch?v=abc123"
            clean("$url&si=trackingcode&t=120", "$url&t=120")
            val functional = "list=PL1&index=4&loop=1&controls=0&start=5&end=77&t=1m#t=12"
            clean("$url&feature=shared&si=two&$functional", "$url&$functional")
            clean("$url&feature=experimental&si=z", "$url&feature=experimental")
        }
        clean("https://youtu.be/foo?feature=youtu.be", "https://youtu.be/foo")
    }

    @Test fun postsAndServiceBoundaries() {
        val cleaned = mapOf(
            "www.instagram.com/reel/ABC123/" to "igsh=trackingcode",
            "instagram.com/p/a" to "igshid=z&igsi=hi",
            "x.com/example/status/123456789" to "s=20&t=trackingcode",
            "mobile.twitter.com/name/status/12/photo/1" to "s=46&t=x&cxt=1&ref_src=x",
            "x.com/i/web/status/212" to "s=20",
            "www.facebook.com/photo/" to "mibextid=1&fbclid=2",
            "www.tiktok.com/@a/video/123" to "_t=x&_r=1&share_link_id=z&share_app_id=x",
            "old.reddit.com/r/abc/comments/42/test/" to "share_id=x&ref_campaign=top",
            "www.linkedin.com/posts/item" to "trackingId=x&trk=y&lipi=z",
            "www.amazon.co.uk/Item/dp/B012345678/" to "tag=aa-21&linkCode=xy",
            "amazon.com/gp/product/B012345678" to "tag=aa-21&linkId=abc",
            "open.spotify.com/track/1234" to "si=x&dlsi=x",
            "www.threads.net/@me/post/12" to "xmt=me&igshid=abcd",
            "threads.com/@me/post/a" to "xmt=123",
            "pinterest.com/pin/123/" to "epik=3",
            "www.snapchat.com/spotlight/abc" to "ScCid=xyz",
            "bsky.app/profile/user.test/post/a" to "ref_src=embed&ref_url=https%3A%2F%2Fsite.io",
        )
        cleaned.forEach { (path, removal) ->
            clean("https://$path?$removal&id=123", "https://$path?id=123")
        }
        clean("https://facebook.com/permalink.php?story_fbid=32&id=55&fbclid=ad&mibextid=test",
            "https://facebook.com/permalink.php?story_fbid=32&id=55")
        listOf(
            "youtube.com.evil.org/watch?si=a", "fakeinstagram.com/p/foo?igsh=x",
            "x.com/search?q=cat&s=1&t=time", "twitter.com/a/status/text?s=1&t=4",
            "x.com/status/1?s=1", "x.com.evil.org/a/status/1?t=1", "fakeyoutu.be/a?si=x",
            "amazon.com/s?k=phone&tag=filter", "amazon.co.uk.test.io/dp/1234567890?tag=t",
            "bsky.app/profile/a/post/b?ref_src=other", "bsky.app/search?t=a&s=1",
            "open.spotify.com/playlist/xyz?si=z&pt=private&utm_source=copy",
            "tiktok.com/search?t=x&_t=foo", "pin.it/abc?epik=x", "t.co/redirect?ref=abc",
        ).forEach { clean("https://$it") }
    }

    @Test fun paragraphsAndPunctuation() {
        clean("Try (https://youtu.be/abc?si=x),\n  then ‘https://a.org/z?gclid=y’!",
            "Try (https://youtu.be/abc),\n  then ‘https://a.org/z’!")
        clean("“https://a.org/z?utm_source=x#frag”. [https://a.org/abc_(def)?fbclid=y].",
            "“https://a.org/z#frag”. [https://a.org/abc_(def)].")
        clean("<https://a.org/a?gclid=x> https://a.org/b?gclid=x,https://b.org/?utm_id=3",
            "<https://a.org/a> https://a.org/b,https://b.org/")
        clean("https://a.org/?utm_id=x\u00a0https://b.org/?ttclid=x", "https://a.org/\u00a0https://b.org/")
        clean("https://a.org/?q=(one)&gclid=x.", "https://a.org/?q=(one).")
        clean("https://a.org/a#?utm_source=x")
    }

    @Test fun bareLinksAndSensitiveRoutes() {
        clean("See youtu.be/ID?si=track&t=25, www.example.org/?utm_source=copy.",
            "See youtu.be/ID?t=25, www.example.org/.")
        clean("X.com/author/status/123?s=20&t=attr", "X.com/author/status/123")
        clean("M.YOUTUBE.COM/watch?si=thing&v=one#play", "M.YOUTUBE.COM/watch?v=one#play")
        clean("open.spotify.com/track/ABC?si=tracking", "open.spotify.com/track/ABC")
        clean("www.instagram.com/reel/abc?igshid=x", "www.instagram.com/reel/abc")
        for (url in listOf(
            "ftp://www.example.org/a?utm_source=copy", "name@youtu.be/a?si=x",
            "dir/youtu.be/a?si=x", "fakeyoutu.be/a?si=x", "file:youtu.be/a?si=x",
            "C:\\www.example.org\\?utm_source=copy", "www.example.org/reset?utm_campaign=y",
            "www.example.org/?mode=resetPassword&oobCode=A&utm_medium=abc",
            "https://example.org/file?resourcekey=ABC&utm_campaign=123",
            "https://example.org/temp?AWSAccessKeyId=ABC&gclid=123",
            "https://example.org/confirmEmail?utm_medium=123",
            "https://example.org/file?passcode=hello&fbclid=ABC",
            "https://t.me/joinchat/a?utm_source=share",
            "https://venmo.com/u/name?utm_source=share", "https://square.link/u/abc?gclid=foo",
            "https://x.com/author%2Fstatus%2F123?s=2&t=other",
            "https://example.org/a?utm_source=x#%aa", "https://example.org/s?utm_source=b#%0A",
        )) clean(url)
    }

    @Test fun accessParametersInFragmentRoutesAndPathParameters() {
        for (tail in listOf(
            "#code=xyz", "#/finish?state=abc", "#sig=123&other=2", "#file?%6Bey=xyz",
            "#/open?x=1&Expires=abc", "#part;hmac=x", "#?X-Amz-Date=123", "#%73ig%3Dz",
        )) clean("https://example.org/doc?gclid=x$tail")
        clean("https://example.org/file;sig=q?utm_medium=x")
        clean("https://example.org/reader;key=xyz?utm_medium=x")
        clean("https://example.org/read?utm_medium=x#key-points", "https://example.org/read#key-points")
        clean("https://example.org/read?utm_medium=x#q=key&part=one", "https://example.org/read#q=key&part=one")
    }

    @Test fun protectedRoutesSignaturesAndMalformedText() {
        for (key in listOf("Signature", "X-Amz-Signature", "X-Goog-Credential", "auth", "access_token",
            "code", "token", "key", "api_key", "authuser", "sig", "sig%6Eature", "Policy", "code_challenge",
            "expires", "session_id", "hmac", "hash", "password", "invite", "payment_intent")) {
            clean("https://a.org/files?$key=private&utm_medium=abc")
        }
        for (path in listOf("password/reset", "reset-password", "invite/abc", "invitations/9", "login",
            "%61uth", "pay/abc", "payment", "checkout", "oauth2/authorize", "verify-email", "join/1")) {
            clean("https://a.org/$path?gclid=x")
        }
        listOf(
            "https://discord.gg/key?utm_source=x", "https://pay.example.org/i?fbclid=x",
            "https://a.org/?fbclid=x#access_token=123", "https://a.org/?utm_source=x&redirect=https://b.org",
            "https://a.org/?utm_source=x&url=https%3A%2F%2Fb.org", "https://a.org/?=a&gclid=x",
            "https://a.org/m%zz?gclid=x", "https://a.org/?gclid=%aa", "https://a.org:99999/?gclid=x",
            "https://a..org/?gclid=x", "https:///nohost?gclid=x", "https://user:pass@a.org/?gclid=x",
            "https://a.org/?x=1&&gclid=x", "https://a.org/?x=1&amp;gclid=x", "https://a.org/?gclid=x&",
            "ftp://a.org/?gclid=abc", "somehttps://a.org/?gclid=abc", "https://a.org/?",
        ).forEach { clean(it) }
    }

    @Test fun randomRepeatedFieldsPreserveOrder() {
        val random = Random(214)
        repeat(1200) {
            val keep = mutableListOf<String>()
            val fields = List(random.nextInt(1, 16)) {
                if (random.nextBoolean()) "utm_campaign=${random.nextInt()}"
                else "${listOf("p", "q", "ref", "v", "source").random(random)}=${random.nextInt()}%2B".also(keep::add)
            }
            val prefix = "https://example.org:8080/path"
            val query = if (keep.isEmpty()) "" else keep.joinToString("&", "?")
            clean("$prefix?${fields.joinToString("&")}#ok", "$prefix$query#ok")
        }
    }
}
