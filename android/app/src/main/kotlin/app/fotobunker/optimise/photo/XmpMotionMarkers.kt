package app.fotobunker.optimise.photo

// The patterns start at the colon, so any namespace prefix matches without a leading `[\w.-]+` that would be tried
// from every position of a long run of letters (quadratic time). Each has one `\s*` run after a fixed start, which
// fails in linear time.
private val MOTION_ON = Regex(""":(?:MotionPhoto|MicroVideo)(?:\s*=\s*["']1["']|\s*>\s*1\s*<)""")
private val MOTION_ITEM = Regex(""":Semantic(?:\s*=\s*["']MotionPhoto["']|\s*>\s*MotionPhoto\s*<)""")
private val VIDEO_OFFSET = Regex(""":MicroVideoOffset(?:\s*=\s*["']0*[1-9][0-9]*["']|\s*>\s*0*[1-9][0-9]*\s*<)""")

/**
 * True when XMP text marks a motion photo: an indicator (`MotionPhoto`, `MicroVideo`) set to 1, a container item with
 * the semantic `MotionPhoto`, or a non-zero `MicroVideoOffset`. The item and the offset count whatever the indicator
 * says, because an indicator of 0 can be left in a file that still has a video appended. An indicator of 0 alone, with
 * no item or offset, is a still photo.
 */
internal fun xmpSaysMotion(xmp: String): Boolean =
    MOTION_ON.containsMatchIn(xmp) || MOTION_ITEM.containsMatchIn(xmp) || VIDEO_OFFSET.containsMatchIn(xmp)
