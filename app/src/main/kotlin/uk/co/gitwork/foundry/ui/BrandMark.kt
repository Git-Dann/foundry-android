package uk.co.gitwork.foundry.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.Brand

/** A tool's own logo on a white tile, so it reads the same in light and dark. */
@Composable
fun BrandMark(brand: Brand, modifier: Modifier = Modifier, size: Dp = 32.dp) =
    MarkTile(brand.drawable, modifier, size, if (brand.isIcon) 0.dp else size * 0.2f)

/** [margin] is the white round a bare mark; an icon that already reaches its edges has none. */
@Composable
fun MarkTile(@DrawableRes drawable: Int, modifier: Modifier = Modifier, size: Dp = 32.dp, margin: Dp = size * 0.2f) {
    val shape = RoundedCornerShape(size * 0.27f)
    Box(modifier.size(size).clip(shape).background(Color.White).border(0.5.dp, Color.Black.copy(alpha = 0.1f), shape)) {
        Image(painterResource(drawable), null, Modifier.fillMaxSize().padding(margin))
    }
}

private val Brand.isIcon get() = this == Brand.APP_STORE || this == Brand.TRELLO || this == Brand.MIRO || this == Brand.LINKEDIN

/** Drawn by the brands themselves, from the Iconify and Simple Icons libraries. */
@get:DrawableRes
private val Brand.drawable: Int get() = when (this) {
    Brand.APP_STORE -> R.drawable.brand_app_store
    Brand.APPLE -> R.drawable.brand_apple
    Brand.GOOGLE_PLAY -> R.drawable.brand_google_play
    Brand.GOOGLE_ANALYTICS -> R.drawable.brand_google_analytics
    Brand.GOOGLE_CLOUD -> R.drawable.brand_google_cloud
    Brand.GOOGLE_DRIVE -> R.drawable.brand_google_drive
    Brand.GOOGLE_MEET -> R.drawable.brand_google_meet
    Brand.GOOGLE_CALENDAR -> R.drawable.brand_google_calendar
    Brand.GMAIL -> R.drawable.brand_gmail
    Brand.GOOGLE_DOCS -> R.drawable.brand_google_docs
    Brand.GOOGLE_SHEETS -> R.drawable.brand_google_sheets
    Brand.FIREBASE -> R.drawable.brand_firebase
    Brand.GEMINI -> R.drawable.brand_gemini
    Brand.SLACK -> R.drawable.brand_slack
    Brand.GITHUB -> R.drawable.brand_github
    Brand.GITLAB -> R.drawable.brand_gitlab
    Brand.BITBUCKET -> R.drawable.brand_bitbucket
    Brand.FIGMA -> R.drawable.brand_figma
    Brand.X -> R.drawable.brand_x
    Brand.INSTAGRAM -> R.drawable.brand_instagram
    Brand.LINKEDIN -> R.drawable.brand_linkedin
    Brand.DRIBBBLE -> R.drawable.brand_dribbble
    Brand.BEHANCE -> R.drawable.brand_behance
    Brand.MEDIUM -> R.drawable.brand_medium
    Brand.MIRO -> R.drawable.brand_miro
    Brand.VERCEL -> R.drawable.brand_vercel
    Brand.NETLIFY -> R.drawable.brand_netlify
    Brand.SUPABASE -> R.drawable.brand_supabase
    Brand.WORDPRESS -> R.drawable.brand_wordpress
    Brand.WEBFLOW -> R.drawable.brand_webflow
    Brand.SHOPIFY -> R.drawable.brand_shopify
    Brand.SQUARESPACE -> R.drawable.brand_squarespace
    Brand.WIX -> R.drawable.brand_wix
    Brand.FRAMER -> R.drawable.brand_framer
    Brand.NOTION -> R.drawable.brand_notion
    Brand.LINEAR -> R.drawable.brand_linear
    Brand.CLICKUP -> R.drawable.brand_clickup
    Brand.JIRA -> R.drawable.brand_jira
    Brand.TRELLO -> R.drawable.brand_trello
    Brand.ASANA -> R.drawable.brand_asana
    Brand.STRIPE -> R.drawable.brand_stripe
    Brand.MIXPANEL -> R.drawable.brand_mixpanel
    Brand.POSTHOG -> R.drawable.brand_posthog
    Brand.SENTRY -> R.drawable.brand_sentry
    Brand.CLOUDFLARE -> R.drawable.brand_cloudflare
    Brand.DIGITALOCEAN -> R.drawable.brand_digitalocean
    Brand.RAILWAY -> R.drawable.brand_railway
    Brand.RENDER -> R.drawable.brand_render
    Brand.EXPO -> R.drawable.brand_expo
    Brand.LOOM -> R.drawable.brand_loom
    Brand.YOUTUBE -> R.drawable.brand_youtube
    Brand.AIRTABLE -> R.drawable.brand_airtable
    Brand.DROPBOX -> R.drawable.brand_dropbox
    Brand.AWS -> R.drawable.brand_aws
    Brand.MONGODB -> R.drawable.brand_mongodb
    Brand.ANDROID -> R.drawable.brand_android
}
