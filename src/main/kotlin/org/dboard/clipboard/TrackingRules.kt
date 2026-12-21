// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.clipboard

/** All names are compared after decoding and lowercasing. Never change retained bytes. */
internal object TrackingRules {
    val bareSites = setOf(
        "youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be", "instagram.com",
        "x.com", "twitter.com", "mobile.twitter.com", "facebook.com", "fb.watch", "tiktok.com",
        "reddit.com", "redd.it", "linkedin.com", "open.spotify.com", "threads.net", "threads.com",
        "pinterest.com", "pinterest.co.uk", "snapchat.com", "bsky.app",
    )
    val generic = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "utm_id", "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid",
        "mc_cid", "mc_eid", "_hsenc", "_hsmi", "ttclid", "twclid", "sccid",
    )

    val youtubeFeatures = setOf("share", "shared", "youtu.be", "emb_title", "emb_logo", "player_embedded")
    val instagram = setOf("igsh", "igshid", "igsi")
    val threads = setOf("xmt", "igshid")
    val status = setOf("s", "t", "cxt", "ref_src", "refsrc", "ref_url")
    val linkedin = setOf("trk", "trkcampaign", "trackingid", "lipi")
    val spotify = setOf("si", "dlsi", "sp_cid", "pi")
    val reddit = setOf("share_id", "correlation_id", "ref_campaign", "ref_source")
    val tiktok = setOf(
        "_r", "_t", "share_app_id", "share_link_id", "share_region", "social_share_type",
        "share_author_id", "sender_device", "is_from_webapp", "tt_from", "referer_video_id",
    )
    val amazon = setOf("tag", "linkcode", "linkid", "ascsubtag")
    val amazonSites = setOf(
        "com", "co.uk", "ca", "com.au", "com.br", "com.mx", "co.jp", "de", "fr", "it", "es",
        "nl", "in", "se", "pl", "sg", "ae", "com.tr", "sa", "be",
    ).map { "amazon.$it" }
    private val xPost = Regex("/(?:[a-zA-Z0-9_]{1,15}|i/web)/status(?:es)?/[0-9]+(?:/(?:photo|video)/[0-9]+)?/?")
    private val item = Regex("/(?:[^/]+/)?(?:dp|gp/product|gp/aw/d)/[a-zA-Z0-9]{10}(?:/.*)?")
    private val tiktokPost = Regex("/@[^/]+/(?:video|photo)/[0-9]+/?")
    private val spotifyContent = Regex("/(?:intl-[a-z]{2}/)?(?:track|album|artist|episode|playlist|show)/[^/]+/?")
    private val blueskyPost = Regex("/profile/[^/]+/post/[^/]+/?")

    fun hostMatches(host: String, root: String) = host == root || host.endsWith(".$root")

    fun drop(host: String, path: String, name: String, value: String, params: Map<String, String>): Boolean {
        if (name in generic) return true
        fun site(root: String) = hostMatches(host, root)
        return when {
            site("youtube.com") || host == "youtu.be" || host == "www.youtu.be" ->
                name == "si" || name == "feature" && value in youtubeFeatures
            site("instagram.com") -> name in instagram
            site("threads.com") || site("threads.net") -> name in threads
            site("x.com") || site("twitter.com") -> name in status && xPost.matches(path)
            site("facebook.com") || host == "fb.watch" -> name == "mibextid"
            site("tiktok.com") -> name in tiktok && tiktokPost.matches(path)
            site("reddit.com") || host == "redd.it" -> name in reddit
            site("linkedin.com") -> name in linkedin
            host == "open.spotify.com" -> name in spotify && spotifyContent.matches(path) && "pt" !in params
            host == "bsky.app" -> blueskyPost.matches(path) && params["ref_src"] == "embed" &&
                (name == "ref_src" || name == "ref_url")
            site("pinterest.com") || site("pinterest.co.uk") -> name == "epik" && path.startsWith("/pin/")
            name in amazon -> item.matches(path) && amazonSites.any { site(it) }
            else -> false
        }
    }
}

internal object ProtectedLinks {
    private val protectedKeys = setOf(
        "sig", "signature", "signed", "sign", "hmac", "mac", "hash", "digest", "checksum", "policy",
        "expires", "expiry", "expire", "exp", "expires_at", "validuntil", "key", "keyid", "key-pair-id",
        "code", "auth", "authorization", "oauth", "oauth_token", "session", "sid", "sso", "state",
        "code_challenge", "code_verifier", "nonce", "jwt", "secret", "password", "passwd", "pwd", "otp", "pin", "credential", "api_key",
        "apikey", "ticket", "assertion", "client_id", "redirect_uri", "samlrequest", "samlresponse",
        "authuser", "confirmation", "challenge", "access", "magic", "security", "hashkey", "h",
        "oobcode", "authkey", "authcode", "auth_key", "auth_code", "awsaccesskeyid", "resourcekey",
        "accesskey", "access_key", "accesscode", "access_code", "clientsecret", "client_secret",
        "signedurl", "signed_url", "passcode", "passkey", "passphrase",
    )
    private val specialName = Regex(
        "token|signature|password|invite|invitation|payment|reset|session|authenticat|verification|" +
            "signedrequest|signed_request|^x-(amz|goog|ms)-",
    )
    private val protectedRoute = Regex(
        "(?:^|[^a-z0-9])(?:auth|oauth2?|authorize|authorization|authenticate|sso|saml|login|logout|" +
            "log-in|sign-in|sign-up|signin|signup|signed|account|accounts|magic|magiclink|forgot|" +
            "reset|recovery|recover|password|passwordreset|resetpassword|verify|verification|confirm|" +
            "validate|activate|activation|redeem|invite|invites|invitation|invitations|join|accept|enrol|" +
            "checkout|pay|payment|payments|invoice|billing|purchase|order|wallet|unsubscribe|token|" +
            "access|approve|consent|secure|passkey|passcode|joinchat|onboarding|register|" +
            "registration|signon|logon|linkaccount|authcallback|oauthcallback|" +
            "passwordless|twofactor|confirmemail|verifyemail|emailverification)(?:$|[^a-z0-9])",
    )
    private val protectedHosts = listOf(
        "paypal.com", "paypal.me", "stripe.com", "checkout.com", "discord.gg", "meet.google.com",
        "zoom.us", "chat.whatsapp.com", "teams.microsoft.com", "teams.live.com", "accounts.google.com",
        "cash.app", "venmo.com", "square.link", "gpay.app.goo.gl", "wise.com", "revolut.me",
        "wa.me", "signal.group", "groupme.com", "calendly.com", "calendar.google.com",
    )

    // Fragment routers and semicolon-delimited path parameters can carry
    // the same credentials as a conventional query. Match field names only.
    private val field = Regex("""(?:^|[?;&])([^?;&=/]+)=""")

    private fun hasAccessFields(value: String) = '=' in value && field.findAll(value).any {
        val name = it.groupValues[1]
        name in protectedKeys || specialName.containsMatchIn(name)
    }

    fun protected(host: String, path: String, fragment: String, keys: Set<String>): Boolean {
        if (protectedHosts.any { TrackingRules.hostMatches(host, it) }) return true
        if (host == "open.spotify.com" && "pt" in keys) return true
        if (host == "t.me" && path.startsWith("/+")) return true
        if (protectedRoute.containsMatchIn(host) || protectedRoute.containsMatchIn(path)) return true
        if (protectedRoute.containsMatchIn(fragment) || specialName.containsMatchIn(fragment)) return true
        if (hasAccessFields(fragment) || hasAccessFields(path)) return true
        return keys.any { key -> key in protectedKeys || specialName.containsMatchIn(key) ||
            protectedRoute.containsMatchIn(key) }
    }
}
