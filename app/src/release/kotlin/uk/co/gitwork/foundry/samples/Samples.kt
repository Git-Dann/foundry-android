package uk.co.gitwork.foundry.samples

import okhttp3.Interceptor
import uk.co.gitwork.foundry.session.AppModel

/** Sample data is for development builds only. */
object Samples {
    val interceptor: Interceptor? = null
    val signIn: (suspend (AppModel) -> Unit)? = null
    val clientSignIn: (suspend (AppModel) -> Unit)? = null
}
