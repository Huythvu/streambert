package tv.streambert

// Desktop index.js BLOCKED_HOSTS plus TV rules. Leave shared Google API and font
// hosts alone. Match host labels, never substrings in media paths or queries.
internal object PlayerBlocklist {
    private val exact = setOf(
        "1037973644.rsc.cdn77.org",
        "1158060716.rsc.cdn77.org",
        "1376341044.rsc.cdn77.org",
        "5mq.get64t9vqg8pnbex1y463o.rest",
        "73ed366d3137ec936bd60b1184467776.com",
        "7jtjubf8p5kq7x3z2.u3qleufcm6vure326ktfpbj.cfd",
        "908df012d9bb72e6d26b41054588d758.com",
        "acscdn.com",
        "adeptspiritual.com",
        "adexchangeclear.com",
        "adright.xml-v4.ak-is2.net",
        "adservice.google.com",
        "adservice.google.de",
        "amavhxdlofklxjg.xyz",
        "americanacademyofthermology.org",
        "analytics.google.com",
        "autorepairworcester.com",
        "b7510.com",
        "bvtpk.com",
        "cdn.adx1.com",
        "cdn.pncloudfl.com.cdn.cloudflare.net",
        "csp-reporting.cloudflare.com",
        "d2pf0ys5xus6n.cloudfront.net",
        "epicgameshubham.com",
        "gillyspencie.com",
        "googletagmanager.com",
        "googletagservices.com",
        "gt.unbrownunflat.com",
        "hameltnoummos.com",
        "im.malocacomals.com",
        "imasdk.googleapis.com",
        "improving.duckduckgo.com",
        "intelligenceadx.com",
        "kettledroopingcontinuation.com",
        "llvpn.com",
        "lt.taloseempest.com",
        "mc.yandex.com",
        "mc.yandex.ru",
        "mdstats.info",
        "my.rtmark.net",
        "nf.sixmossin.com",
        "openfpcdn.io",
        "pc.alloviewroll.com",
        "pgo99.com",
        "phruk.org",
        "preferencenail.com",
        "protrafficinspector.com",
        "realizationnewestfangs.com",
        "rzjzjnavztycv.online",
        "s10.histats.com",
        "stats.g.doubleclick.net",
        "tmstr4.cloudnestra.com",
        "tmstr4.neonhorizonworkshops.com",
        "users.videasy.net",
        "usrpubtrk.com",
        "veselchaga.link",
        "wayfarerorthodox.com",
        "weirdopt.com",
        "welcomingexpulsion.com",
        "woxaglasuy.net",
        "www.calculating-laugh.com",
        "www.google-analytics.com",
        "www.googletagmanager.com"
    )
    private val domains = setOf(
        "adsterra.com",
        "adskeeper.com",
        "adskeeper.co.uk",
        "adnxs.com",
        "adsrvr.org",
        "exoclick.com",
        "exosrv.com",
        "googlesyndication.com",
        "hilltopads.com",
        "monetag.com",
        "popads.net",
        "popcash.net",
        "profitableratecpm.com",
        "propellerads.com",
        "pubmatic.com",
        "rubiconproject.com",
        "trafficjunky.net",
        "trafficstars.com",
        "umami.vidfast.vc",
        "nc313wwmv2z816r5h2.cfd",
        "ujtz8m15vepr3igye.rest",
        "aarems.org",
        "ads-twitter.com",
        "adsco.re",
        "aelwynvel.com",
        "aerionvel.com",
        "ahacdn.me",
        "alloha.tv",
        "ancillammmm.com",
        "asemquips.cfd",
        "bancadeltempoidea.org",
        "bawrelcuttail.com",
        "blockadsnot.com",
        "brushetenglandagacant.qpon",
        "canseealltheugline.org",
        "cdn4ads.com",
        "cepesbritons.qpon",
        "cloudflareinsights.com",
        "coiffesreal.qpon",
        "cometslourdy.cfd",
        "connatix.com",
        "cruzswim.org",
        "cysyjucymudity.com",
        "darnobedienceupscale.com",
        "datariaarpent.com",
        "deedwaifpleas.org",
        "derricknationtop.com",
        "directyp.org",
        "doubleclick.net",
        "e89d45b16370ee7e43daeaf6ce8d9547.com",
        "eifitcannotke.org",
        "embercascademaple.com",
        "facebook.com",
        "fakerstoterframing.qpon",
        "gamesrevenue.com",
        "getaim.org",
        "google-analytics.com",
        "hubeamily.com",
        "hyaloidsatury.com",
        "imp-mintads.site",
        "ixiondartman.com",
        "jwpltx.com",
        "karthliunstagy.com",
        "luugy.com",
        "mgid.com",
        "myangular.life",
        "nimbusgrovelodge.com",
        "nresystems.com",
        "oceanicdreamcove.com",
        "pncloudfl.com",
        "pushaffiliate.net",
        "pusleybrand.cyou",
        "pxltag.com",
        "rapidadexchange.com",
        "rstprgapipt.com",
        "runative-syndicate.com",
        "saidairakas.com",
        "sainwertapr.com",
        "sarplerlacunes.qpon",
        "shankedunwindy.cyou",
        "soakysecrets.com",
        "solarcyclonesky.com",
        "srvqk3.com",
        "stummelbeelbow.com",
        "tabaxirethnize.cyou",
        "tantrajoni.cfd",
        "thatdisform.cyou",
        "thyriswh.cyou",
        "todditehexarch.com",
        "tryedesign.com",
        "tsyndicate.com",
        "ukankingwithea.com",
        "uniolaicecaps.com",
        "usrpubtrck.com",
        "uuidksinc.net",
        "varnishtala.cyou",
        "vdrk.site",
        "webvisor.org",
        "xadsmart.com",
        "yadro.ru"
    )

    // Consecutive HLS segments normally share one host. Never cache path decisions.
    @Volatile private var lastAllowed: String? = null

    // Vidfast plays inline. Reject third-party frame documents, never generic
    // fetches (the media host can change and WebView omits Sec-Fetch-Dest).
    fun blocksFrame(provider: MovieProvider, host: String?, accept: String?): Boolean =
        provider == MovieProvider.VIDFAST &&
            (accept?.startsWith("text/html", ignoreCase = true) == true ||
                accept?.startsWith("application/xhtml+xml", ignoreCase = true) == true) &&
            !host.equals(provider.host, ignoreCase = true) &&
            host?.endsWith("." + provider.host, ignoreCase = true) != true

    fun blocks(host: String?, path: String? = null): Boolean {
        if (host == null || host == lastAllowed) return false
        var name = host.lowercase(java.util.Locale.ROOT).trimEnd('.')
        if (name == "yt3.ggpht.com") return path?.startsWith("/ytc/") == true
        if (name in exact) return true
        while (true) {
            if (name in domains) return true
            val dot = name.indexOf('.')
            if (dot < 0) {
                lastAllowed = host
                return false
            }
            name = name.substring(dot + 1)
        }
    }
}
