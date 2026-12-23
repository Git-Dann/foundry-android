package uk.co.gitwork.foundry.session

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.auth.AuthTabIntent

/** Opens an address in Chrome's Auth Tab and returns where it finished. */
class AuthTabContract : ActivityResultContract<Uri, Uri?>() {
    override fun createIntent(context: Context, input: Uri): Intent =
        AuthTabIntent.Builder().build().intent.setData(input)
            .setPackage(BrowserSignIn.browser(context))
            .putExtra(AuthTabIntent.EXTRA_REDIRECT_SCHEME, BrowserSignIn.SCHEME)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == AuthTabIntent.RESULT_OK }
}
