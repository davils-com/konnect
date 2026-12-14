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

plugins {
    id("konnect.host-jni-library")
}

kreate {
    project {
        description = "What every local connection between processes in Konnect is made of: addresses, access, peers, " +
            "connections, framing and the platform primitives of Unix domain sockets and Windows named pipes."
    }
}

dependencies {
    commonMainApi(libs.kore.core)
    commonMainApi(libs.kore.kheck)
    commonMainApi(libs.kollect.core)
    commonMainApi(libs.konfetti.core)
    commonMainApi(libs.kotlinx.coroutines.core)
    commonMainApi(libs.kotlinx.io.bytestring)
    commonMainApi(libs.kotlinx.io.core)
    commonMainApi(libs.katalog.files)
    commonMainApi(libs.knot.platform)

    constraints {
        commonMainApi(libs.kotlinx.atomicfu)
    }
}

val nativePlatforms: List<String> = listOf("windows-x86_64", "windows-aarch64")

val nativeLibraries: NamedDomainObjectProvider<Configuration> = configurations.register("nativeLibraries") {
    description = "The native library of every platform, which the consumers of konnect-ipc-core receive at runtime " +
        "on the JVM."
    isCanBeConsumed = false
    isCanBeResolved = false
}

nativePlatforms.forEach { platform ->
    val coordinates = provider { "${project.group}:${project.name}-$platform:${project.version}" }
    dependencies.addProvider(nativeLibraries.name, coordinates)
}

val publishedRuntime: String = "jvmRuntimeElements-published"

configurations.matching { configuration -> configuration.name == publishedRuntime }.configureEach {
    extendsFrom(nativeLibraries.get())
}

val testConfigurations: Set<String> = setOf("commonUnitTestImplementation", "commonIntegrationTestImplementation")

configurations.matching { configuration -> configuration.name in testConfigurations }.configureEach {
    dependencies.add(project.dependencies.create(libs.kotlinx.coroutines.test.get()))
    dependencies.add(project.dependencies.create(libs.konfetti.testing.get()))
}

configurations.matching { configuration -> configuration.name == "commonUnitTestImplementation" }.configureEach {
    dependencies.add(project.dependencies.project(mapOf("path" to ":konnect-testing")))
}
