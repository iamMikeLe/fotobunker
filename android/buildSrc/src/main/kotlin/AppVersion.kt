/** The app's version name and code, read from a git tag such as `v1.2.3` or `v1.2.3-rc.1`. */
data class AppVersion(val name: String, val code: Int) {
    companion object {
        // vMAJOR.MINOR.PATCH, an optional pre-release (-rc.1) and the extra part git describe
        // adds after a tag (-4-gabc1234).
        private val tagPattern = Regex("""^v?(\d+)\.(\d+)\.(\d+)(-.+)?$""")
        private val describeSuffix = Regex("""-\d+-g[0-9a-f]+$""")

        /**
         * The code is MMmmpprr: major, minor and patch take two digits each, and the last two digits
         * are 99 for a release, 01 for a pre-release and 00 for a build after the tag, so a release
         * always has a higher code than its candidates.
         */
        fun fromTag(tag: String): AppVersion? {
            val match = tagPattern.matchEntire(tag.trim()) ?: return null
            val (major, minor, patch) = match.destructured
            val suffix = match.groupValues[4]
            val stage =
                when {
                    suffix.isEmpty() -> 99
                    describeSuffix.containsMatchIn(suffix) -> 0
                    else -> 1
                }
            val code = major.toInt() * 1_00_00_00 + minor.toInt() * 1_00_00 + patch.toInt() * 100 + stage
            return AppVersion(tag.trim().removePrefix("v"), code)
        }
    }
}
