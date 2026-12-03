/*
 * Copyright 2026 Davils
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:Suppress("UnstableApiUsage")

import com.davils.kreate.testing.KotestModule
import com.davils.kreate.testing.LegacyTestPolicy
import org.gradle.accessors.dm.LibrariesForLibs

plugins {
    id("konnect.base")
}

val parallelForks: Int = maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
val libs: LibrariesForLibs = the<LibrariesForLibs>()
val koreTesting: String = notationOf(libs.kore.testing.get())

fun notationOf(library: MinimalExternalModuleDependency): String =
    "${library.module}:${library.versionConstraint.requiredVersion}"

kreate {
    project {
        tests {
            enabled = true
            ignoreFailures = false
            failOnNoDiscoveredTests = true
            legacyTestSourceSet = LegacyTestPolicy.FAIL
            maxParallelForks = parallelForks

            report {
                enabled = true
                xml = true
                html = true
            }

            kotest {
                enabled = true
                modules = listOf(KotestModule.ASSERTIONS, KotestModule.PROPERTY, KotestModule.JUNIT_XML)
                addJUnitPlatformLauncher = true
            }

            suites {
                named("unitTest") {
                    nonJvmTargets = true
                    dependencies {
                        implementation(koreTesting)
                    }
                }
                named("integrationTest") {
                    enabled = false
                }
            }
        }
    }
}
