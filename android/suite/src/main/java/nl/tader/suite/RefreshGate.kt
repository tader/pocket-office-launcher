package nl.tader.suite

/** Coalesces requests on the UI thread while one refresh is queued or running. */
internal class RefreshGate {
    private var running = false
    private var pending = false

    fun request(): Boolean {
        if (running) {
            pending = true
            return false
        }
        running = true
        return true
    }

    fun finish(): Boolean {
        running = false
        return pending.also { pending = false }
    }
}
