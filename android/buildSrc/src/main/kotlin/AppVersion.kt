/** The app's version name and code, read from a git tag such as `v1.2.3` or `v1.2.3-rc.1`. */
data class AppVersion(
    val name: String,
    val code: Int,
) {
    companion object {
        // vMAJOR.MINOR.PATCH, an optional -rc.N or -beta.N, and the -N-gSHA that git describe adds
        // when there are commits after the tag.
        private val tagPattern = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-(?:rc|beta)\.(\d+))?(?:-(\d+)-g[0-9a-f]+)?$""")
        private const val RELEASE = 99

        /**
         * The code is MMmmppss: major, minor and patch take two digits each (minor and patch below 100),
         * and ss is the pre-release number (1-98) or 99 for the release. A build after a release tag takes
         * the next patch's 00 slot; after a pre-release tag it keeps that pre-release's code. Returns
         * null for anything else.
         */
        fun fromTag(tag: String): AppVersion? {
            val trimmed = tag.trim()
            val match = tagPattern.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val preRelease = match.groupValues[4].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val afterTag = match.groupValues[5].isNotEmpty()
            if (major > 2000 || minor > 99 || patch > 99) return null
            if (match.groupValues[4].isNotEmpty() && preRelease !in 1..98) return null

            val code =
                when {
                    afterTag && preRelease == null -> {
                        if (patch + 1 > 99) return null
                        code(major, minor, patch + 1, 0)
                    }
                    else -> code(major, minor, patch, preRelease ?: RELEASE)
                }
            return AppVersion(trimmed.removePrefix("v"), code)
        }

        private fun code(
            major: Int,
            minor: Int,
            patch: Int,
            stage: Int,
        ) = major * 1_00_00_00 + minor * 1_00_00 + patch * 100 + stage
    }
}
