package io.github.siteblocker

import io.github.siteblocker.dns.Domains

/** A well-known site the add field can suggest, searchable by its Korean or English name. */
data class Site(val domain: String, val ko: String, val en: String, val aliases: List<String> = emptyList()) {
    fun name(korean: Boolean) = if (korean) ko else en
}

/** Catalogue of commonly blocked sites, for autocomplete in the add field. */
object Sites {
    val ALL: List<Site> = listOf(
        Site("youtube.com", "유튜브", "YouTube", listOf("유튭", "yt")),
        Site("instagram.com", "인스타그램", "Instagram", listOf("인스타", "insta")),
        Site("tiktok.com", "틱톡", "TikTok"),
        Site("x.com", "X (트위터)", "X (Twitter)", listOf("트위터", "엑스", "twitter")),
        Site("facebook.com", "페이스북", "Facebook", listOf("페북", "fb")),
        Site("threads.net", "스레드", "Threads", listOf("쓰레드")),
        Site("reddit.com", "레딧", "Reddit"),
        Site("netflix.com", "넷플릭스", "Netflix", listOf("넷플")),
        Site("twitch.tv", "트위치", "Twitch"),
        Site("chzzk.naver.com", "치지직", "CHZZK", listOf("chzzk")),
        Site("sooplive.co.kr", "SOOP (아프리카TV)", "SOOP (AfreecaTV)", listOf("숲", "아프리카", "아프리카tv", "afreeca", "soop")),
        Site("discord.com", "디스코드", "Discord", listOf("디코")),
        Site("pinterest.com", "핀터레스트", "Pinterest"),
        Site("namu.wiki", "나무위키", "Namuwiki", listOf("namu")),
        Site("dcinside.com", "디시인사이드", "DCinside", listOf("디시", "dc")),
        Site("fmkorea.com", "에펨코리아", "FMKorea", listOf("펨코", "fm")),
        Site("theqoo.net", "더쿠", "theqoo"),
        Site("ruliweb.com", "루리웹", "Ruliweb"),
        Site("inven.co.kr", "인벤", "Inven"),
        Site("clien.net", "클리앙", "Clien"),
        Site("ppomppu.co.kr", "뽐뿌", "Ppomppu"),
        Site("instiz.net", "인스티즈", "instiz"),
        Site("pann.nate.com", "네이트판", "Nate Pann", listOf("판")),
        Site("everytime.kr", "에브리타임", "Everytime", listOf("에타")),
        Site("teamblind.com", "블라인드", "Blind"),
        Site("comic.naver.com", "네이버 웹툰", "Naver Webtoon", listOf("웹툰")),
        Site("webtoons.com", "웹툰 (글로벌)", "Webtoon", listOf("webtoon")),
        Site("page.kakao.com", "카카오페이지", "KakaoPage", listOf("카카오 페이지")),
        Site("news.naver.com", "네이버 뉴스", "Naver News", listOf("뉴스")),
        Site("naver.com", "네이버", "Naver"),
        Site("daum.net", "다음", "Daum"),
        Site("coupang.com", "쿠팡", "Coupang"),
        Site("aliexpress.com", "알리익스프레스", "AliExpress", listOf("알리")),
        Site("temu.com", "테무", "Temu"),
        Site("amazon.com", "아마존", "Amazon"),
        Site("musinsa.com", "무신사", "Musinsa"),
        Site("tving.com", "티빙", "TVING"),
        Site("wavve.com", "웨이브", "Wavve"),
        Site("coupangplay.com", "쿠팡플레이", "Coupang Play"),
        Site("disneyplus.com", "디즈니+", "Disney+", listOf("디즈니플러스", "디즈니")),
        Site("laftel.net", "라프텔", "Laftel"),
        Site("9gag.com", "9GAG", "9GAG"),
        Site("tumblr.com", "텀블러", "Tumblr"),
        Site("linkedin.com", "링크드인", "LinkedIn"),
        Site("snapchat.com", "스냅챗", "Snapchat"),
        Site("store.steampowered.com", "스팀", "Steam", listOf("steam")),
        Site("roblox.com", "로블록스", "Roblox"),
        Site("chess.com", "체스닷컴", "Chess.com", listOf("체스")),
        Site("op.gg", "OP.GG", "OP.GG", listOf("롤", "opgg")),
        Site("upbit.com", "업비트", "Upbit"),
        Site("bithumb.com", "빗썸", "Bithumb"),
        // Mostly for the allow list in block-all mode.
        Site("kakao.com", "카카오톡", "KakaoTalk", listOf("카톡", "카카오", "kakaotalk")),
        Site("google.com", "구글", "Google"),
        Site("docs.google.com", "구글 문서", "Google Docs"),
        Site("classroom.google.com", "구글 클래스룸", "Google Classroom", listOf("클래스룸")),
        Site("mail.google.com", "지메일", "Gmail"),
        Site("wikipedia.org", "위키백과", "Wikipedia", listOf("위키피디아")),
        Site("notion.so", "노션", "Notion"),
        Site("chatgpt.com", "챗GPT", "ChatGPT", listOf("챗지피티", "gpt")),
        Site("claude.ai", "클로드", "Claude"),
        Site("ebsi.co.kr", "EBSi", "EBSi", listOf("ebs")),
        Site("megastudy.net", "메가스터디", "Megastudy"),
        Site("papago.naver.com", "파파고", "Papago"),
        Site("dict.naver.com", "네이버 사전", "Naver Dictionary", listOf("사전")),
    )

    private val byDomain = ALL.associateBy { it.domain }

    fun find(domain: String): Site? = byDomain[domain]

    /**
     * Sites matching what's typed so far ("유튜", "you", "https://www.insta"), best first:
     * a name or the domain starting with it, then a part of the domain, then anywhere inside.
     * Sites already covered by [added] are left out.
     */
    fun search(query: String, added: Set<String>, limit: Int = 5): List<Site> {
        val q = clean(query)
        if (q.isEmpty()) return emptyList()
        return ALL.asSequence()
            .mapNotNull { site -> rank(site, q)?.let { site to it } }
            .filterNot { covered(it.first, added) }
            .sortedBy { it.second } // stable, so ties keep catalogue (popularity) order
            .take(limit)
            .map { it.first }
            .toList()
    }

    private fun covered(site: Site, added: Set<String>) = Domains.matchingRule(site.domain, added) != null

    private fun rank(site: Site, q: String): Int? {
        val names = (listOf(site.ko, site.en) + site.aliases).map(::clean)
        val labels = site.domain.split('.')
        return when {
            names.any { it.startsWith(q) } || site.domain.startsWith(q) -> 0
            labels.any { it.startsWith(q) } -> 1
            q.length >= 2 && (names.any { q in it } || q in site.domain) -> 2
            else -> null
        }
    }

    /** Lowercase, without scheme, "www.", path or spaces, so typed URLs and names compare alike. */
    internal fun clean(raw: String): String = raw.trim().lowercase()
        .substringAfter("://")
        .removePrefix("www.")
        .substringBefore('/')
        .filterNot { it.isWhitespace() }
}
