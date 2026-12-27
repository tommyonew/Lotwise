package dev.lotwise.buildlogic

import org.gradle.api.InvalidUserCodeException
import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.kotlin.dsl.withType

/**
 * Fails the build when this feature depends on another feature or on the exchange (SPEC.md §8).
 *
 * The rule covers every configuration, so debug code and tests are no way around it. It runs while
 * Gradle configures the module, so every build fails, whatever its tasks are.
 */
internal fun Project.forbidOtherFeaturesAndExchange() {
    val feature = path
    configurations.configureEach {
        dependencies.withType<ProjectDependency>().configureEach {
            val solution = solutionWithout(path)
            // The Android plugin makes the tests of a module depend on the module itself.
            if (solution != null && path != feature) {
                throw InvalidUserCodeException("$feature must not depend on $path. $solution")
            }
        }
    }
}

/** What a feature does instead of using [module], or null when it may use it. */
private fun solutionWithout(module: String): String? = when {
    module.startsWith(":feature:") ->
        "Use a callback instead, and let :app connect the two (SPEC.md D-05)."

    module == ":core:exchange" ->
        "Use a repository of :core:data instead (SPEC.md §8)."

    else -> null
}
