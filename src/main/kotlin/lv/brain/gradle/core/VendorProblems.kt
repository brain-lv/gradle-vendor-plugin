/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.GradleException
import org.gradle.api.logging.Logger
import org.gradle.api.problems.ProblemGroup
import org.gradle.api.problems.ProblemId
import org.gradle.api.problems.Problems
import org.gradle.api.problems.Severity
import org.gradle.util.GradleVersion

/**
 * Reports the findings of the checks to Gradle's Problems API as well, so they show in the problems report of the build
 * (`build/reports/problems/problems-report.html`) and in IDEs that read it, with the details and what to do.
 *
 * The API took its current form in Gradle 8.13; on older versions only the log line is written. The build log and the
 * failures stay as they are: a problem is reported in addition, never instead.
 */
internal class VendorProblems(private val problems: Problems?) {
    /** Reports a finding the build goes on with, and writes [details] to [logger] as a warning. */
    fun warn(logger: Logger, id: String, label: String, details: String, solution: String? = null) {
        report(id, label, details, solution, error = false)
        logger.warn(details)
    }

    /** Reports a finding that stops the build, then throws it. */
    fun fail(id: String, label: String, details: String, solution: String? = null): Nothing {
        report(id, label, details, solution, error = true)
        throw GradleException(details)
    }

    /** [fail] when [fail] is true, otherwise [warn]. */
    fun warnOrFail(fail: Boolean, logger: Logger, id: String, label: String, details: String, solution: String? = null) {
        if (fail) fail(id, label, details, solution) else warn(logger, id, label, details, solution)
    }

    private fun report(id: String, label: String, details: String, solution: String?, error: Boolean) {
        val target = problems ?: return
        if (!SUPPORTED) return
        try {
            Reporter.report(target, id, label, details, solution, error)
        } catch (e: LinkageError) {
            // An API of a newer or older Gradle than this plugin was built against: the log line is enough.
        } catch (e: RuntimeException) {
            // Reporting must never be the reason a build fails.
        }
    }

    companion object {
        /** Writes log lines and throws, without reporting problems: for code that runs outside a task. */
        val NONE = VendorProblems(null)

        private val SUPPORTED: Boolean = GradleVersion.current().baseVersion >= GradleVersion.version("8.13")

        /** Where the checks are explained. */
        const val DOCS = "https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/delivery-checks.md"
    }
}

/** Only loaded on Gradle 8.13 or newer. */
private object Reporter {
    private val GROUP = ProblemGroup.create("lv-brain-vendor", "Vendor SDK")

    fun report(problems: Problems, id: String, label: String, details: String, solution: String?, error: Boolean) {
        problems.reporter.report(ProblemId.create(id, label, GROUP)) {
            details(details)
            solution?.let { solution(it) }
            documentedAt(VendorProblems.DOCS)
            severity(if (error) Severity.ERROR else Severity.WARNING)
        }
    }
}
