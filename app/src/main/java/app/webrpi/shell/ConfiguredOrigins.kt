package app.webrpi.shell

/**
 * The sites a build suggests on a first run, generated at build time from the
 * environment. There is no address in the source: a build without one starts
 * with an empty list. The suggestions are ordinary sites once added, so none
 * of them is permanent.
 */
object ConfiguredOrigins {
    val default: String? = BuildConfig.DEFAULT_ORIGIN.takeIf { it.isNotBlank() }?.let {
        checkNotNull(OriginPolicy.normalize(it)) { "Invalid generated default origin" }
    }
    val development: String? = BuildConfig.DEVELOPMENT_ORIGIN.takeIf { it.isNotBlank() }?.let {
        checkNotNull(OriginPolicy.normalize(it)) { "Invalid generated development origin" }
    }
}
