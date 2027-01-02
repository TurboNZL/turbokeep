package app.turbokeep

/** The core (native/jni): JSON in, JSON out. It decides everything; this app carries its requests and draws its screens. */
object Rust {
    init { System.loadLibrary("turbokeep") }
    @JvmStatic external fun core(name: String, args: String): String
}
