package dev.lotwise.buildlogic

import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Which modules a feature may use (SPEC.md §8, D-05), tried out on a small sample project that
 * applies the real feature plugin.
 *
 * The builds only run `help`. That configures every module, compiles nothing and needs no download.
 */
class FeatureDependenciesTest {
    @get:Rule
    val sample = TemporaryFolder(File("build/tmp").apply { mkdirs() })

    @Test
    fun `a feature that uses only allowed modules builds`() {
        sampleWhereFeatureOneHas(
            """
            implementation(project(":core:data"))
            implementation(project(":core:model"))
            implementation(project(":core:ui"))
            """,
        ).build()
    }

    @Test
    fun `a feature that depends on another feature fails the build`() {
        val output = sampleWhereFeatureOneHas("""implementation(project(":feature:two"))""")
            .buildAndFail().output

        assertContains(output, ":feature:one must not depend on :feature:two")
        assertContains(output, "Use a callback instead, and let :app connect the two")
    }

    @Test
    fun `a feature that depends on the exchange fails the build`() {
        val output = sampleWhereFeatureOneHas("""implementation(project(":core:exchange"))""")
            .buildAndFail().output

        assertContains(output, ":feature:one must not depend on :core:exchange")
        assertContains(output, "Use a repository of :core:data instead")
    }

    @Test
    fun `debug code of a feature must not depend on another feature either`() {
        val output = sampleWhereFeatureOneHas("""debugImplementation(project(":feature:two"))""")
            .buildAndFail().output

        assertContains(output, ":feature:one must not depend on :feature:two")
    }

    @Test
    fun `tests of a feature must not use the test fixtures of the exchange either`() {
        val output = sampleWhereFeatureOneHas(
            """testImplementation(testFixtures(project(":core:exchange")))""",
        ).buildAndFail().output

        assertContains(output, ":feature:one must not depend on :core:exchange")
    }

    private fun sampleWhereFeatureOneHas(dependencies: String): GradleRunner {
        val modules = listOf(
            ":core:data",
            ":core:exchange",
            ":core:model",
            ":core:ui",
            ":feature:one",
            ":feature:two",
        )
        modules.forEach { File(sample.root, it.replace(':', '/')).mkdirs() }

        write("settings.gradle.kts", modules.joinToString("\n") { """include("$it")""" })
        // The feature plugin takes its versions from the catalog, so the sample gets the real one.
        write("gradle/libs.versions.toml", File("../gradle/libs.versions.toml").readText())
        // The build runs next to Gradle, the Kotlin daemon and the test JVM on 8 GB of memory.
        write("gradle.properties", "org.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=512m")
        write("feature/one/build.gradle.kts", featureBuildFile("one", dependencies))
        write("feature/two/build.gradle.kts", featureBuildFile("two", dependencies = ""))

        return GradleRunner.create()
            .withProjectDir(sample.root)
            .withTestKitDir(File("build/testkit").absoluteFile)
            .withPluginClasspath()
            .withArguments("help")
    }

    private fun featureBuildFile(name: String, dependencies: String) =
        """
        plugins {
            id("lotwise.android.feature")
        }

        android {
            namespace = "sample.$name"
        }

        dependencies {
            $dependencies
        }
        """.trimIndent()

    private fun write(path: String, text: String) {
        File(sample.root, path).apply { parentFile.mkdirs() }.writeText(text)
    }

    private fun assertContains(output: String, message: String) =
        assertTrue("Expected \"$message\" in:\n$output", message in output)
}
