package app.waywatch

/** Bridge to the Rust library. */
object Core {
    init { System.loadLibrary("waywatch_core") }
    external fun call(input: ByteArray): ByteArray
    fun run(cmd: String, body: String): String =
        String(call("$cmd\n$body".toByteArray(Charsets.UTF_8)), Charsets.UTF_8)
}
