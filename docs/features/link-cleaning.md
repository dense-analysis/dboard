# Remove tracking parameters from copied links

The switch in DBoard → Clipboard is on by default. Turning it off
does not switch off [history](clipboard.md). Previously removed values
cannot be restored. Cleaning works on the phone without following links.

When Android grants clipboard access, the input method checks new plain
text. If a supported URL changes, the keyboard replaces the system clip.
Standard paste in other apps can then use the same text. If background
access is restricted, try opening DBoard and using its clipboard panel.
The keyboard checks again before inserting a panel item. The app does
not show a notification or toast for automatic cleaning.

For example, copying

    Watch https://www.youtube.com/watch?v=abc123&si=id&t=120.
    Also https://x.com/example/status/123456789?s=20&t=code

produces

    Watch https://www.youtube.com/watch?v=abc123&t=120.
    Also https://x.com/example/status/123456789

## Generic parameters

The list is deliberately narrow. Names are case-insensitive and can be
percent encoded. Matching uses decoded keys. Retained fields use the
original bytes, including repeated keys, order, escaping and fragments.

- utm_source, utm_medium, utm_campaign, utm_term, utm_content, utm_id,
  utm_source_platform, utm_creative_format, utm_marketing_tactic
- fbclid, gclid, dclid, gbraid, wbraid, msclkid, ttclid, twclid, sccid
- mc_cid, mc_eid, _hsenc, _hsmi

Snapchat's ScCid is an ad click ID on landing pages. Snapchat share
paths and codes are preserved. Unrecognised utm fields are preserved.

## Additional scoped rules

- YouTube including mobile, Music and youtu.be removes si. The feature
  values share, shared, youtu.be, emb_title, emb_logo and player_embedded
  qualify. Preserve v, t, start, end, list, index, loop and controls.
- Instagram removes igsh, igshid and igsi. Threads .net and .com remove
  xmt and igshid. Facebook and fb.watch remove mibextid.
- X and Twitter numeric post paths including status photo and video
  suffixes remove s, t, cxt, ref_src, refsrc and ref_url. Search keeps
  these keys. No inferred rules for undocumented new formats.
- TikTok public numbered video and photo paths remove _r, _t,
  share_app_id, share_link_id, share_region, social_share_type,
  share_author_id, sender_device, is_from_webapp, tt_from and
  referer_video_id. Leave short-link paths and search terms intact.
- Reddit and redd.it remove share_id, correlation_id, ref_campaign and
  ref_source. LinkedIn removes trk, trkcampaign, trackingId and lipi.
- Amazon product paths dp, gp/product and gp/aw/d require a ten-character
  product ID. Remove tag, linkCode, linkId and ascsubtag on listed sites.
- Open Spotify music, show, episode and playlist pages remove si, dlsi,
  sp_cid and pi. Links with private playlist key pt are exempt.
- Pinterest US and UK pin paths remove epik. Bluesky post links with
  ref_src=embed remove that parameter and the associated ref_url.

## Exceptions and extension

The scanner handles HTTP and HTTPS links in sentences and multiline
text. It also recognises a leading www. and the named sharing sites
in TrackingRules.bareSites without a scheme. For example,
`youtu.be/ID?si=tracker&t=25` becomes `youtu.be/ID?t=25`. It leaves
punctuation, whitespace, fragments and functional parameters such as
q, id, v, source and ref intact. It skips
malformed hosts, credentials, broken escapes, ambiguous separators,
nested redirects and links over 16,384 code units or 256 fields.
Signature, token, key, code, authentication, reset, invitation, invoice
and payment markers protect the entire URL. DBoard checks credential
fields in fragments and path parameters too. That includes common cloud
file access keys, email verification links, meeting invitations and
payment domains such as PayPal, Stripe, Venmo and Square Link. Encoded
path separators cannot turn a search URL into an X post. Detection is
heuristic.
No offline parser can recognise every private signing convention.
Switch the feature off before copying unusual access links.

Extend TrackingRules.kt after checking the provider and its exceptions.
Use an exact hostname or dot-delimited suffix plus a path predicate for
ambiguous keys. Add removal and preservation examples to LinksTest.kt
and check idempotence. Update this list with the same change. The
original URL cases in Check.kt are retained. See [technical
notes](../technical/clipboard.md) and [research](../research.md).
