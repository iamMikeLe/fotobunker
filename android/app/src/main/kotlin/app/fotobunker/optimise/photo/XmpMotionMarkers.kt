package app.fotobunker.optimise.photo

// Any legal namespace prefix: the markers are matched by name, not by a prefix a writer may change.
private const val NAME = """[\w.-]+:(?:MotionPhoto|MicroVideo)"""
private val MOTION_ON = Regex("""$NAME(?:\s*=\s*["']1["']|\s*>\s*1\s*<)""")
private val MOTION_OFF = Regex("""$NAME(?:\s*=\s*["']0["']|\s*>\s*0\s*<)""")
private val MOTION_ITEM = Regex("""[\w.-]+:Semantic(?:\s*=\s*["']MotionPhoto["']|\s*>\s*MotionPhoto\s*<)""")

/** True when XMP text marks a motion photo: an indicator set to 1, or a MotionPhoto item unless an indicator says 0. */
internal fun xmpSaysMotion(xmp: String): Boolean =
    MOTION_ON.containsMatchIn(xmp) || (MOTION_ITEM.containsMatchIn(xmp) && !MOTION_OFF.containsMatchIn(xmp))
