package uk.co.gitwork.foundry.core.model

import java.net.URI

/** A tool the app can name with its own logo, found from an address or from what a platform is called. */
enum class Brand(val label: String, private vararg val hosts: String) {
    APP_STORE("App Store", "apps.apple.com", "itunes.apple.com"),
    APPLE("Apple", "testflight.apple.com", "appstoreconnect.apple.com", "developer.apple.com"),
    GOOGLE_PLAY("Google Play", "play.google.com"),
    GOOGLE_ANALYTICS("Google Analytics", "analytics.google.com"),
    GOOGLE_CLOUD("Google Cloud", "cloud.google.com"),
    GOOGLE_DRIVE("Google Drive", "drive.google.com"),
    GOOGLE_MEET("Google Meet", "meet.google.com"),
    GOOGLE_CALENDAR("Google Calendar", "calendar.google.com"),
    GMAIL("Gmail", "mail.google.com"),
    GOOGLE_DOCS("Google Docs", "docs.google.com"),
    GOOGLE_SHEETS("Google Sheets", "sheets.google.com"),
    FIREBASE("Firebase", "firebase.google.com", "firebaseapp.com", "web.app"),
    GEMINI("Gemini", "gemini.google.com"),
    SLACK("Slack", "slack.com"),
    GITHUB("GitHub", "github.com", "github.io"),
    GITLAB("GitLab", "gitlab.com"),
    BITBUCKET("Bitbucket", "bitbucket.org"),
    FIGMA("Figma", "figma.com"),
    X("X", "x.com", "twitter.com"),
    INSTAGRAM("Instagram", "instagram.com"),
    LINKEDIN("LinkedIn", "linkedin.com"),
    DRIBBBLE("Dribbble", "dribbble.com"),
    BEHANCE("Behance", "behance.net"),
    MEDIUM("Medium", "medium.com"),
    MIRO("Miro", "miro.com"),
    VERCEL("Vercel", "vercel.app", "vercel.com"),
    NETLIFY("Netlify", "netlify.app", "netlify.com"),
    SUPABASE("Supabase", "supabase.co", "supabase.com"),
    WORDPRESS("WordPress", "wordpress.com", "wordpress.org"),
    WEBFLOW("Webflow", "webflow.io", "webflow.com"),
    SHOPIFY("Shopify", "myshopify.com", "shopify.com"),
    SQUARESPACE("Squarespace", "squarespace.com"),
    WIX("Wix", "wixsite.com", "wix.com"),
    FRAMER("Framer", "framer.app", "framer.website", "framer.com"),
    NOTION("Notion", "notion.so", "notion.site", "notion.com"),
    LINEAR("Linear", "linear.app"),
    CLICKUP("ClickUp", "clickup.com"),
    JIRA("Jira", "atlassian.net"),
    TRELLO("Trello", "trello.com"),
    ASANA("Asana", "asana.com"),
    STRIPE("Stripe", "stripe.com"),
    MIXPANEL("Mixpanel", "mixpanel.com"),
    POSTHOG("PostHog", "posthog.com"),
    SENTRY("Sentry", "sentry.io"),
    CLOUDFLARE("Cloudflare", "cloudflare.com"),
    DIGITALOCEAN("DigitalOcean", "digitalocean.com"),
    RAILWAY("Railway", "railway.app", "railway.com"),
    RENDER("Render", "render.com", "onrender.com"),
    EXPO("Expo", "expo.dev"),
    LOOM("Loom", "loom.com"),
    YOUTUBE("YouTube", "youtube.com", "youtu.be"),
    AIRTABLE("Airtable", "airtable.com"),
    DROPBOX("Dropbox", "dropbox.com"),
    AWS("AWS", "aws.amazon.com", "amazonaws.com"),
    MONGODB("MongoDB", "mongodb.com"),
    ANDROID("Android", "developer.android.com");

    companion object {
        /** The brand an address belongs to: its own site or a subdomain, never a name that only contains it. */
        fun of(address: String?): Brand? {
            val text = address?.trim()?.ifEmpty { null } ?: return null
            val url = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
            val host = url.host?.lowercase() ?: return null
            if (host == "docs.google.com" && url.path.orEmpty().startsWith("/spreadsheets")) return GOOGLE_SHEETS
            return entries.firstOrNull { brand -> brand.hosts.any { host == it || host.endsWith(".$it") } }
        }

        /** From what a platform is called, when it has no address to go by. */
        fun ofPlatform(name: String?): Brand? = when (name.orEmpty().trim().uppercase().replace('_', ' ')) {
            "IOS APP STORE", "IOS", "APP STORE" -> APP_STORE
            "GOOGLE PLAY", "PLAY STORE" -> GOOGLE_PLAY
            "ANDROID" -> ANDROID
            "WORDPRESS" -> WORDPRESS
            else -> null
        }
    }
}
