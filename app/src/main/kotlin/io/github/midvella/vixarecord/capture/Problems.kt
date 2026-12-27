package io.github.midvella.vixarecord.capture

import android.system.ErrnoException
import android.system.OsConstants
import io.github.midvella.vixarecord.R

enum class Problem(val text: Int) {
    PROJECTION(R.string.projection_error),
    ENCODER(R.string.encoder_error),
    NO_FRAMES(R.string.no_frames),
    OPEN_FILE(R.string.file_error),
    WRITE(R.string.write_error),
    FINALIZE(R.string.finalize_error),
    PUBLISH(R.string.publish_error),
    RESERVE(R.string.reserve_error),
    NO_SPACE(R.string.full_error),
    INTERRUPTED(R.string.partial_saved)
}

class CaptureFailure(val problem: Problem, cause: Exception? = null) : Exception(problem.name, cause)

fun Exception.problemOr(default: Problem): Problem {
    val causes = generateSequence<Throwable>(this) { it.cause }.take(12)
    if (causes.any { (it is ErrnoException && it.errno == OsConstants.ENOSPC) ||
            it.message?.contains("ENOSPC") == true }) return Problem.NO_SPACE
    return (this as? CaptureFailure)?.problem ?: default
}

inline fun <T> during(stage: Problem, block: () -> T): T = try {
    block()
} catch (e: Exception) {
    throw CaptureFailure(e.problemOr(stage), e)
}
