package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.string

/** Pulse's scans: one running, one finished with everything in it, one failed and one with no write-up. */
fun pulseSamples(request: SampleRequest): String? = when {
    request.match("api/pulse/scans") != null -> list
    request.match("api/pulse/scans", "POST") != null -> """{"scan":{"id":"s-running"}}"""
    request.match("api/pulse/scans/{}/stream") != null -> "data: {\"type\":\"meta\",\"scan\":{\"status\":\"RUNNING\",\"checksCompletedAt\":null},\"totalChecks\":214}\n\n"
    request.match("api/pulse/scans/{}/findings") != null -> decisions
    request.match("api/pulse/scans/{}/findings", "PUT") != null || request.match("api/pulse/scans/{}/findings/task", "POST") != null -> decisions
    request.match("api/pulse/scans/{}/diff") != null -> changes
    request.match("api/pulse/scans/{}/share", "POST") != null -> """{"isShared":true,"shareToken":"sample"}"""
    request.match("api/pulse/scans/{}/share", "DELETE") != null -> """{"isShared":false,"shareToken":null}"""
    else -> request.match("api/pulse/scans/{}")?.firstOrNull()?.let(::scan)?.let { """{"scan":$it}""" }
}

private fun row(id: String, name: String, client: String?, url: String?, repo: String?, status: String, score: Int?, shared: Boolean, hours: Double) =
    """{"id":"$id","projectName":${string(name)},"clientName":${string(client)},"inputType":"${if (repo == null) "URL" else "GITHUB_REPO"}","inputUrl":${string(url)},
    "inputGithubRepo":${string(repo)},"status":"$status","healthScore":$score,"isShared":$shared,"createdAt":"${ago(hours)}","startedAt":"${ago(hours)}""""

private val list by lazy {
    listOf(
        row("s-running", "Orchard Lane shop", "Orchard Lane", "https://orchardlane.example", null, "RUNNING", null, false, 0.02) + "}",
        row("s-harbour", "Harbour Health", "Harbour Health", "https://www.harbourhealth.example/", null, "COMPLETED", 71, true, 5.0) + "}",
        row("s-failed", "tidewater-api", "Tidewater", null, "tidewater/tidewater-api", "FAILED", null, false, 72.0) + "}",
        row("s-beacon", "Beacon Energy", "Beacon Energy", "https://beacon.example", null, "COMPLETED", 88, false, 120.0) + "}",
        row("s-juniper", "Juniper Studio portfolio", "Juniper Studio", "https://juniper.example/", null, "COMPLETED", 46, false, 216.0) + "}",
    ).joinToString(",", """{"scans":[""", "]}")
}

private fun scan(id: String): String? = when (id) {
    "s-running" -> row(id, "Orchard Lane shop", "Orchard Lane", "https://orchardlane.example", null, "RUNNING", null, false, 0.02) + ""","checks":[]}"""
    "s-failed" -> row(id, "tidewater-api", "Tidewater", null, "tidewater/tidewater-api", "FAILED", null, false, 72.0) +
        ""","errorCode":"SCAN_FAILED","errorMessage":"Pulse couldn\u2019t read this repository.","checks":[]}"""
    "s-harbour" -> row(id, "Harbour Health", "Harbour Health", "https://www.harbourhealth.example/", null, "COMPLETED", 71, true, 5.0) +
        ""","completedAt":"${ago(4.9)}","previousHealthScore":64,"shareToken":"sample","llmAnalysis":{"executiveSummary":"Harbour Health is close to ready. Sign-in and hosting are solid, but the site can be loaded inside another page, and there\u2019s no way to see errors once people are using it. Both are short jobs."},"scoreBreakdown":$breakdown,"checks":[$checks]}"""
    "s-beacon" -> row(id, "Beacon Energy", "Beacon Energy", "https://beacon.example", null, "COMPLETED", 88, false, 120.0) + ""","checks":[$passing]}"""
    "s-juniper" -> row(id, "Juniper Studio portfolio", "Juniper Studio", "https://juniper.example/", null, "COMPLETED", 46, false, 216.0) + ""","aiError":"timeout","checks":[$checks]}"""
    else -> null
}

private val breakdown = """{"byCategory":[
    {"category":"Security","pass":21,"warn":3,"fail":2,"earned":58,"possible":100},{"category":"Observability","pass":1,"warn":1,"fail":1,"earned":22,"possible":50},
    {"category":"Legal & Compliance","pass":9,"warn":1,"fail":0,"earned":88,"possible":100},{"category":"Performance","pass":12,"warn":2,"fail":0,"earned":41,"possible":50},
    {"category":"SEO","pass":18,"warn":1,"fail":0,"earned":47,"possible":50},{"category":"Authentication","pass":7,"warn":0,"fail":0,"earned":50,"possible":50},
    {"category":"Code Quality","pass":0,"warn":0,"fail":0,"earned":0,"possible":0}],"capsApplied":[],"completeness":82,
    "collectors":{"failed":0,"failedNames":[],"unavailable":[{"name":"code","reason":"No repository was given, so nothing about the source code was checked."}]},
    "gate":{"decision":"BLOCKED","blocking":[{"code":"critical","summary":"One critical security check failed."}],"conditional":[],
    "unverified":[{"code":"source","summary":"The source code wasn\u2019t part of this scan."}]}}"""

private fun check(id: String, category: String, label: String, status: String, detail: String? = null, severity: String? = null, evidence: String? = null, confidence: String? = null, reason: String? = null) =
    """{"id":"$id","checkKey":"$id","category":"$category","label":${string(label)},"status":"$status","detail":${string(detail)},"evidence":${string(evidence)},
    "severity":${string(severity)},"confidence":${string(confidence)},"confidenceReason":${string(reason)}}"""

private val passing = listOf(
    check("https", "Security", "HTTPS everywhere", "PASS", "Every page redirects to HTTPS."),
    check("privacy", "Legal & Compliance", "Privacy policy", "PASS", "Linked from the footer."),
    check("titles", "SEO", "Page titles", "PASS"),
    check("sca", "Payments", "Strong customer authentication", "NOT_APPLICABLE", "Nothing is sold here."),
).joinToString(",")

private val checks = listOf(
    check(
        "backup", "Security", "Database backup reachable by anyone", "FAIL",
        "A file at /backup.sql answered with the database\u2019s contents, without asking who was asking. Remediation: Take the file off the web server, move backups to private storage, and change any password it held.",
        "CRITICAL", "GET /backup.sql \u2192 200, 4.2 MB", "HIGH", "Pulse read the file\u2019s first lines.",
    ),
    check(
        "framing", "Security", "Page can be framed by another site", "FAIL",
        "No frame-ancestors rule and no X-Frame-Options header, so another site can load this one inside its own page and trick someone into clicking it.",
        "HIGH", "content-security-policy: default-src \u2019self\u2019", "HIGH",
    ),
    check("errors", "Observability", "Error monitoring", "FAIL", "Nothing on the page reports errors, so a crash in someone\u2019s browser is never seen.", "MEDIUM", null, "MEDIUM", "It could be reported from the server, which Pulse can\u2019t see."),
    check("images", "Performance", "Images sent larger than shown", "WARN", "Three images are more than twice the size they\u2019re drawn at.", "LOW", null, "HIGH"),
    check("contact", "Security", "Security contact file", "WARN", "There\u2019s no /.well-known/security.txt, so someone who finds a problem has nowhere to report it.", "LOW", null, "HIGH"),
    check("hreflang", "Global Distribution", "Other languages declared", "WARN", "The page doesn\u2019t say which languages it comes in.", "LOW", null, "HIGH"),
    check("cache", "Performance", "Images kept by the browser", "WARN", "Pictures are fetched again on every visit.", "MEDIUM", null, "HIGH"),
    check("descriptions", "SEO", "Page descriptions", "WARN", "Four pages share one description.", "LOW", null, "HIGH"),
    check("cookies", "Legal & Compliance", "Cookies set before consent", "WARN", "Two are set as the page loads.", "MEDIUM", null, "HIGH"),
    check("status", "Observability", "Status page", "WARN", "There\u2019s nowhere to see whether the service is up.", "LOW", null, "LOW"),
    check("session", "Authentication", "Session renewed after sign-in", "INCONCLUSIVE", "Pulse wasn\u2019t given a test account, so it couldn\u2019t sign in to see."),
    check("logs", "Roles & Permissions", "Admin actions are logged", "EVIDENCE_REQUIRED", "This can\u2019t be seen from outside. It needs someone to show the log."),
).joinToString(",") + "," + passing

private val decisions = """{"clientId":"c-harbour","states":[
    {"checkKey":"hreflang","decision":"ACCEPTED_RISK","note":"English only for now.","decidedByName":"Priya Shah"},{"checkKey":"errors","taskId":"t1"}]}"""

private val changes by lazy {
    fun item(key: String, label: String, category: String, detail: String? = null) = """{"checkKey":"$key","label":${string(label)},"category":"$category","detail":${string(detail)}}"""
    """{"diff":{"previousCompletedAt":"${ago(336.0)}","summary":"Two things were fixed and one is new since last time.",
    "fixed":[${item("https", "HTTPS everywhere", "Security")},${item("titles", "Page titles", "SEO")}],"regressed":[],
    "newIssues":[${item("backup", "Database backup reachable by anyone", "Security")}],
    "unverified":[${item("session", "Session renewed after sign-in", "Authentication", "Pulse wasn\u2019t given a test account this time.")}]}}"""
}
