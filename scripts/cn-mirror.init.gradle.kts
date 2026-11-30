import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import java.net.URI

val CN_MAVEN_CENTRAL = "https://maven.aliyun.com/repository/central"
val CN_GOOGLE = "https://maven.aliyun.com/repository/google"
val CN_GRADLE_PLUGIN = "https://maven.aliyun.com/repository/gradle-plugin"

fun rewrite(url: String): String {
    val u = url.trimEnd('/')
    return when {
        u.startsWith("https://cache-redirector.jetbrains.com/repo1.maven.org/maven2") ||
        u.startsWith("https://cache-redirector.jetbrains.com/maven-central") ||
        u.startsWith("https://repo1.maven.org/maven2") ||
        u.startsWith("https://repo.maven.apache.org/maven2") -> CN_MAVEN_CENTRAL

        u.startsWith("https://cache-redirector.jetbrains.com/dl.google.com/dl/android/maven2") ||
        u.startsWith("https://cache-redirector.jetbrains.com/maven.google.com") ||
        u.startsWith("https://maven.google.com") ||
        u.startsWith("https://dl.google.com/dl/android/maven2") -> CN_GOOGLE

        u.startsWith("https://cache-redirector.jetbrains.com/plugins.gradle.org/m2") ||
        u.startsWith("https://cache-redirector.jetbrains.com/plugins.gradle.org") ||
        u.startsWith("https://plugins.gradle.org/m2") ||
        u.startsWith("https://plugins.gradle.org") -> CN_GRADLE_PLUGIN

        else -> u
    }
}

fun rewriteRepos(repos: org.gradle.api.artifacts.dsl.RepositoryHandler) {
    repos.withType(MavenArtifactRepository::class.java).configureEach {
        val old = url.toString()
        val newUrl = rewrite(old)
        if (old != newUrl) {
            url = URI(newUrl)
        }
    }
}

gradle.settingsEvaluated {
    rewriteRepos(pluginManagement.repositories)
    rewriteRepos(dependencyResolutionManagement.repositories)
}

gradle.beforeProject {
    rewriteRepos(repositories)
    rewriteRepos(buildscript.repositories)
}
