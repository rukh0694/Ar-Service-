package care.app

/** Loads native libraries once, safely. Solo/Visual ID use OpenCV Mat before Marker Mode may ever open. */
object NativeLibs {
    @Volatile private var openCvTried = false
    @Volatile var openCvLoaded = false
        private set
    @Volatile var openCvError: String? = null
        private set

    @Synchronized fun loadOpenCv(): Boolean {
        if (openCvLoaded) return true
        if (openCvTried) return false
        openCvTried = true
        return try {
            System.loadLibrary("opencv_java4")
            openCvLoaded = true
            Diag.log("native", "OpenCV native library loaded")
            true
        } catch (t: Throwable) {
            openCvError = t.message ?: t.javaClass.simpleName
            Diag.log("native", "OpenCV native load failed: $openCvError")
            false
        }
    }
}
