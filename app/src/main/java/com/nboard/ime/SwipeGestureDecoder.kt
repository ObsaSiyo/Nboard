package com.nboard.ime

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A point in screen coordinates. The decoder intentionally uses the same coordinate
 * space as the rendered keys so location, not only the gesture's abstract shape,
 * helps disambiguate nearby words.
 */
internal data class SwipePoint(
    val x: Float,
    val y: Float
)

internal data class SwipeGeometryMatch(
    val word: String,
    val score: Float,
    val startDistance: Float,
    val endDistance: Float
)

/** Relative importance of each term of the template-match score; tuned on real swipes (SwipeRealDataBenchmarkTest). */
internal data class SwipeScoreWeights(
    val aligned: Float = 0.36f,
    val dtw: Float = 0.5f,
    val direction: Float = 0.14f,
    val start: Float = 0.12f,
    val end: Float = 0.18f,
    val length: Float = 0.08f,
    val resamplePoints: Int = SWIPE_RESAMPLE_POINT_COUNT,
    /** Mean distance of each letter key, taken in word order, to its best trace point (a missing or out-of-order letter costs a lot). */
    val keyAlign: Float = 0.4f,
    /** Mean distance of the trace from the straight-line path through the word's keys (penalises detours through other letters). */
    val deviation: Float = 0f
)

private data class PreparedSwipePath(
    val points: List<SwipePoint>,
    val length: Float
)

private const val SWIPE_RESAMPLE_POINT_COUNT = 24
private const val SWIPE_DTW_BAND_RADIUS = 5
private const val SWIPE_POINT_EPSILON = 0.01f

internal fun resampleSwipePath(
    source: List<SwipePoint>,
    pointCount: Int = SWIPE_RESAMPLE_POINT_COUNT
): List<SwipePoint> {
    if (source.isEmpty() || pointCount <= 0) return emptyList()
    if (pointCount == 1) return listOf(source.first())

    val points = ArrayList<SwipePoint>(source.size)
    source.forEach { point ->
        val previous = points.lastOrNull()
        if (previous == null || distance(previous, point) >= SWIPE_POINT_EPSILON) {
            points.add(point)
        }
    }
    if (points.size == 1) {
        return List(pointCount) { points.first() }
    }

    val cumulative = FloatArray(points.size)
    for (index in 1 until points.size) {
        cumulative[index] = cumulative[index - 1] + distance(points[index - 1], points[index])
    }
    val totalLength = cumulative.last()
    if (totalLength < SWIPE_POINT_EPSILON) {
        return List(pointCount) { points.first() }
    }

    val result = ArrayList<SwipePoint>(pointCount)
    var segmentIndex = 1
    repeat(pointCount) { sampleIndex ->
        val targetDistance = totalLength * sampleIndex / (pointCount - 1)
        while (segmentIndex < cumulative.lastIndex && cumulative[segmentIndex] < targetDistance) {
            segmentIndex++
        }
        val fromIndex = (segmentIndex - 1).coerceAtLeast(0)
        val segmentLength = cumulative[segmentIndex] - cumulative[fromIndex]
        val fraction = if (segmentLength < SWIPE_POINT_EPSILON) {
            0f
        } else {
            (targetDistance - cumulative[fromIndex]) / segmentLength
        }
        val from = points[fromIndex]
        val to = points[segmentIndex]
        result.add(
            SwipePoint(
                x = from.x + (to.x - from.x) * fraction,
                y = from.y + (to.y - from.y) * fraction
            )
        )
    }
    return result
}

internal fun buildSwipeWordTemplate(
    foldedWord: String,
    keyCenters: Map<Char, SwipePoint>
): List<SwipePoint>? {
    if (foldedWord.length < 2) return null
    val result = ArrayList<SwipePoint>(foldedWord.length)
    var previousChar: Char? = null
    foldedWord.forEach { char ->
        if (!char.isLetter()) return null
        if (char != previousChar) {
            result.add(keyCenters[char] ?: return null)
            previousChar = char
        }
    }
    return result.takeIf { it.size >= 2 }
}

internal fun rankSwipeGeometryCandidates(
    trace: List<SwipePoint>,
    foldedCandidates: Collection<String>,
    keyCenters: Map<Char, SwipePoint>,
    keySize: Float,
    endpointLimit: Float = SWIPE_GEOMETRY_ENDPOINT_LIMIT,
    weights: SwipeScoreWeights = SwipeScoreWeights()
): List<SwipeGeometryMatch> {
    if (trace.size < 2 || keyCenters.isEmpty() || keySize <= 0f) return emptyList()
    val preparedTrace = preparePath(trace, weights.resamplePoints) ?: return emptyList()
    val traceStart = preparedTrace.points.first()
    val traceEnd = preparedTrace.points.last()

    return foldedCandidates.mapNotNull { foldedWord ->
        // Reject on the endpoints before allocating the word's template; same test as below, without the list.
        val startCenter = keyCenters[foldedWord.firstOrNull() ?: return@mapNotNull null]
        val endCenter = keyCenters[foldedWord.last()]
        if (startCenter != null && endCenter != null &&
            (distance(traceStart, startCenter) / keySize > endpointLimit ||
                distance(traceEnd, endCenter) / keySize > endpointLimit)
        ) return@mapNotNull null
        val template = buildSwipeWordTemplate(foldedWord, keyCenters) ?: return@mapNotNull null
        val startDistance = distance(traceStart, template.first()) / keySize
        val endDistance = distance(traceEnd, template.last()) / keySize
        if (startDistance > endpointLimit || endDistance > endpointLimit) {
            return@mapNotNull null
        }
        val preparedTemplate = preparePath(template, weights.resamplePoints) ?: return@mapNotNull null
        SwipeGeometryMatch(
            word = foldedWord,
            score = geometryScore(
                trace = preparedTrace,
                template = preparedTemplate,
                keys = template,
                keySize = keySize,
                startDistance = startDistance,
                endDistance = endDistance,
                weights = weights
            ),
            startDistance = startDistance,
            endDistance = endDistance
        )
    }.sortedBy { it.score }
}

private fun preparePath(source: List<SwipePoint>, pointCount: Int): PreparedSwipePath? {
    if (source.size < 2) return null
    val resampled = resampleSwipePath(source, pointCount)
    if (resampled.size < 2) return null
    return PreparedSwipePath(
        points = resampled,
        length = pathLength(source)
    )
}

private fun geometryScore(
    trace: PreparedSwipePath,
    template: PreparedSwipePath,
    keys: List<SwipePoint>,
    keySize: Float,
    startDistance: Float,
    endDistance: Float,
    weights: SwipeScoreWeights
): Float {
    val alignedDistance = trace.points.indices
        .sumOf { index ->
            distance(trace.points[index], template.points[index]).toDouble()
        }
        .toFloat() / trace.points.size / keySize

    val dtwDistance = bandedDtwDistance(trace.points, template.points, keySize)
    val directionDifference = directionDifference(trace.points, template.points)
    val longerLength = max(trace.length, template.length).coerceAtLeast(keySize)
    val lengthDifference = abs(trace.length - template.length) / longerLength

    val keyAlignment = if (weights.keyAlign == 0f) 0f else keyAlignment(trace.points, keys, keySize)
    val deviation = if (weights.deviation == 0f) 0f else pathDeviation(trace.points, keys, keySize)
    return alignedDistance * weights.aligned +
        dtwDistance * weights.dtw +
        directionDifference * weights.direction +
        startDistance * weights.start +
        endDistance * weights.end +
        lengthDifference * weights.length +
        keyAlignment * weights.keyAlign +
        deviation * weights.deviation
}

/** Monotone assignment of the word's keys to trace points: dynamic programme over (key, trace index). */
private fun keyAlignment(trace: List<SwipePoint>, keys: List<SwipePoint>, keySize: Float): Float {
    var previous = FloatArray(trace.size) { distance(trace[it], keys[0]) }
    for (key in 1 until keys.size) {
        val current = FloatArray(trace.size)
        var best = Float.POSITIVE_INFINITY
        for (index in trace.indices) {
            best = min(best, previous[index])
            current[index] = best + distance(trace[index], keys[key])
        }
        previous = current
    }
    return previous.min() / keys.size / keySize
}

private fun pathDeviation(trace: List<SwipePoint>, keys: List<SwipePoint>, keySize: Float): Float {
    var total = 0f
    for (point in trace) {
        var nearest = Float.POSITIVE_INFINITY
        for (segment in 1 until keys.size) nearest = min(nearest, distanceToSegment(point, keys[segment - 1], keys[segment]))
        total += nearest
    }
    return total / trace.size / keySize
}

private fun distanceToSegment(point: SwipePoint, from: SwipePoint, to: SwipePoint): Float {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared < 1e-9f) 0f else (((point.x - from.x) * dx + (point.y - from.y) * dy) / lengthSquared).coerceIn(0f, 1f)
    return distance(point, SwipePoint(from.x + dx * t, from.y + dy * t))
}

private fun bandedDtwDistance(
    trace: List<SwipePoint>,
    template: List<SwipePoint>,
    keySize: Float
): Float {
    val width = template.size
    var previous = FloatArray(width + 1) { Float.POSITIVE_INFINITY }
    previous[0] = 0f

    trace.indices.forEach { traceIndex ->
        val current = FloatArray(width + 1) { Float.POSITIVE_INFINITY }
        val row = traceIndex + 1
        val fromColumn = max(1, row - SWIPE_DTW_BAND_RADIUS)
        val toColumn = min(width, row + SWIPE_DTW_BAND_RADIUS)
        for (column in fromColumn..toColumn) {
            val localCost = distance(trace[traceIndex], template[column - 1]) / keySize
            current[column] = localCost + minOf(
                previous[column],
                current[column - 1],
                previous[column - 1]
            )
        }
        previous = current
    }
    return previous[width] / max(trace.size, template.size)
}

private fun directionDifference(
    trace: List<SwipePoint>,
    template: List<SwipePoint>
): Float {
    var total = 0f
    var samples = 0
    for (index in 1 until min(trace.size, template.size)) {
        val traceDx = trace[index].x - trace[index - 1].x
        val traceDy = trace[index].y - trace[index - 1].y
        val templateDx = template[index].x - template[index - 1].x
        val templateDy = template[index].y - template[index - 1].y
        val traceLength = hypot(traceDx.toDouble(), traceDy.toDouble()).toFloat()
        val templateLength = hypot(templateDx.toDouble(), templateDy.toDouble()).toFloat()
        if (traceLength < SWIPE_POINT_EPSILON || templateLength < SWIPE_POINT_EPSILON) {
            continue
        }
        val cosine = ((traceDx * templateDx + traceDy * templateDy) /
            (traceLength * templateLength)).coerceIn(-1f, 1f)
        total += (1f - cosine) / 2f
        samples++
    }
    return if (samples == 0) 1f else total / samples
}

private fun pathLength(points: List<SwipePoint>): Float {
    var total = 0f
    for (index in 1 until points.size) {
        total += distance(points[index - 1], points[index])
    }
    return total
}

private fun distance(first: SwipePoint, second: SwipePoint): Float {
    return hypot(
        (second.x - first.x).toDouble(),
        (second.y - first.y).toDouble()
    ).toFloat()
}

/**
 * Letters a swipe may have started on: the key under the finger plus any key whose centre is within [radius] key
 * sizes. Fingers routinely land on a neighbour of the intended first letter, so restricting candidates to the key
 * under the finger alone discards the right word before it is scored.
 */
internal fun swipeStartLetters(
    start: SwipePoint,
    keyCenters: Map<Char, SwipePoint>,
    keySize: Float,
    radius: Float = SWIPE_START_RADIUS
): List<Char> {
    if (keyCenters.isEmpty() || keySize <= 0f) return emptyList()
    val byDistance = keyCenters.entries.sortedBy { distance(start, it.value) }
    return byDistance.filterIndexed { index, entry -> index == 0 || distance(start, entry.value) / keySize <= radius }
        .map { it.key }
}
