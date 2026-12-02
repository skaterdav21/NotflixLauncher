package com.notflix.mobile.updater

/**
 * The TV's `NotflixUpdateSource` (M54): the updater never points at Nuvio while Notflix is active.
 * The configured Notflix repository can be overridden at build time for forks. Its releases can
 * carry both TV and Android phone APKs.
 */
object NotflixUpdateSource {
    data class Repository(val owner: String, val repo: String, val sharedNotflixReleaseFeed: Boolean = false) {
        val url: String get() = "https://github.com/$owner/$repo"
        fun apiUrl(path: String): String = "https://api.github.com/repos/$owner/$repo/$path"
    }

    /** NuvioMobile's own repository, used only with the Nuvio look and no Notflix repository (as the TV). */
    private val nuvio = Repository("NuvioMedia", "NuvioMobile")

    /**
     * A build with a Notflix repository always updates from it, whatever the look. Without one,
     * Notflix gets null (nothing to check) and Nuvio keeps its repository.
     */
    fun resolve(
        notflixActive: Boolean,
        notflixOwner: String = NotflixRepositoryConfig.OWNER,
        notflixRepo: String = NotflixRepositoryConfig.REPO,
    ): Repository? = notflixRepository(notflixOwner, notflixRepo) ?: if (notflixActive) null else nuvio

    fun resolveForCurrentLook(): Repository? {
        val notflix = runCatching {
            com.notflix.mobile.appearance.NotflixAppearanceRepository.ensureLoaded()
            com.notflix.mobile.appearance.NotflixAppearanceRepository.appearance.value == com.notflix.mobile.appearance.AppAppearance.NOTFLIX
        }.getOrDefault(true)
        return resolve(notflix)
    }

    /** Both values are needed; half of the pair counts as not published. */
    fun notflixRepository(owner: String, repo: String): Repository? {
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim()
        return if (cleanOwner.isNotEmpty() && cleanRepo.isNotEmpty()) {
            Repository(cleanOwner, cleanRepo, sharedNotflixReleaseFeed = true)
        } else {
            null
        }
    }
}
