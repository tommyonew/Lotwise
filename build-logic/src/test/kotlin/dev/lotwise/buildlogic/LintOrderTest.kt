package dev.lotwise.buildlogic

import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Lint of the unit tests also reads the code that KSP and Hilt generate for them, so it has to wait
 * for these tasks. Tried out on a sample project with one Android library and one app.
 *
 * Gradle runs tasks in the order in which the build asks for them, unless a rule says otherwise. The
 * sample asks for lint first, so only such a rule can move it to the end. It is a dry run, which
 * prints the order, compiles nothing and needs no download.
 */
class LintOrderTest {
    @Test
    fun `lint of the unit tests of an Android library waits for the generated code`() =
        assertLintWaitsForGeneratedCode(":library")

    @Test
    fun `lint of the unit tests of an app waits for the generated code`() =
        assertLintWaitsForGeneratedCode(":app")

    private fun assertLintWaitsForGeneratedCode(module: String) {
        val order = dryRun.lines()
            .filter { it.startsWith("$module:") }
            .map { it.removePrefix("$module:").substringBefore(' ') }

        val missing = (GENERATORS + LINT) - order.toSet()
        assertTrue("$module has no $missing in:\n$dryRun", missing.isEmpty())
        val late = GENERATORS.filter { order.indexOf(it) > order.indexOf(LINT) }
        assertTrue("$module runs $LINT before $late", late.isEmpty())
    }

    private companion object {
        const val LINT = "lintAnalyzeDebugUnitTest"
        val GENERATORS = listOf(
            "kspDebugUnitTestKotlin",
            "hiltAggregateDepsDebugUnitTest",
            "hiltJavaCompileDebugUnitTest",
        )

        @get:ClassRule
        @JvmStatic
        val sample = TemporaryFolder(File("build/tmp").apply { mkdirs() })

        /** Both tests read the same build, because each build takes seconds. */
        val dryRun: String by lazy {
            write("settings.gradle.kts", """include(":app", ":library")""")
            write("gradle/libs.versions.toml", File("../gradle/libs.versions.toml").readText())
            // Same as in FeatureDependenciesTest, so that both use one Gradle daemon.
            write("gradle.properties", "org.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=512m")
            write("library/build.gradle.kts", buildFile("lotwise.android.library"))
            write(
                "app/build.gradle.kts",
                "import dev.lotwise.buildlogic.configureAndroid\n" +
                    buildFile("com.android.application") + "\nconfigureAndroid(android)",
            )
            GradleRunner.create()
                .withProjectDir(sample.root)
                .withTestKitDir(File("build/testkit").absoluteFile)
                .withPluginClasspath()
                .withArguments(listOf(LINT) + GENERATORS + "--dry-run")
                .build().output
        }

        fun buildFile(androidPlugin: String) =
            """
            plugins {
                id("$androidPlugin")
                id("com.google.devtools.ksp")
                id("com.google.dagger.hilt.android")
            }

            android {
                namespace = "sample"
            }

            dependencies {
                implementation(libs.hilt.android)
                ksp(libs.hilt.compiler)
                kspTest(libs.hilt.compiler)
            }
            """.trimIndent()

        fun write(path: String, text: String) {
            File(sample.root, path).apply { parentFile.mkdirs() }.writeText(text)
        }
    }
}
