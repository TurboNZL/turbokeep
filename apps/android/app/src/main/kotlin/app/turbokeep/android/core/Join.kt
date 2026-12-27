// Connecting, said for somebody who has never heard of a server. What really happened goes in `detail`, which the screen folds away.
package app.turbokeep.android.core

/** What the one button under a failure does: the same again, the camera for another code, or back to the start. */
enum class Fix(val label: String) { AGAIN("Try again"), SCAN("Scan again"), START("Try again") }
data class Failure(val why: String, val fix: Fix, val detail: String = "")

/** `code`: it was tried with a pairing code, not with a username and password. */
fun failureOf(e: Exception, code: Boolean): Failure {
    val detail = e.message ?: e.toString()
    return when ((e as? ApiError)?.status) {
        0 -> Failure("TurboKeep didn't answer. Is it switched on, and is this phone online?", Fix.AGAIN, detail)
        401 -> if (code) Failure("This code has stopped working. Make a new one on your computer.", Fix.SCAN, detail) else Failure("That username or password isn't right.", Fix.START, detail)
        403 -> if (code) Failure("This code can't let this phone in. Make a new one on your computer.", Fix.SCAN, detail) else Failure("Something in front of TurboKeep turned this phone away. A code from your computer gets it past.", Fix.START, detail)
        429 -> Failure("That was wrong too many times. Wait a few minutes.", Fix.START, detail)
        502 -> Failure("Something answered, but it wasn't TurboKeep. Make a new code on your computer.", if (code) Fix.SCAN else Fix.START, detail)
        else -> Failure("TurboKeep answered, but something went wrong there.", Fix.AGAIN, detail)
    }
}

/** What is wrong with a code, or null when it is a good one. */
fun codeProblem(raw: String): String? = when {
    readPairCode(raw) != null -> null
    "KEEP1-" in raw -> "Part of this code is missing. Copy all of it."
    else -> "This isn't a TurboKeep code. They start with KEEP1."
}
