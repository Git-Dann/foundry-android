package uk.co.gitwork.foundry.core.api

/** A slug or an id as one path segment: a slash in it is escaped too. */
val String.urlPathEncoded: String
    get() = buildString {
        for (byte in this@urlPathEncoded.encodeToByteArray()) {
            val char = (byte.toInt() and 0xFF).toChar()
            if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~!$&'()*+,;=:@") append(char)
            else append("%%%02X".format(byte))
        }
    }
