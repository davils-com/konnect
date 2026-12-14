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
    id("konnect.host-library")
}

kreate {
    project {
        description = "The server side of local connections in Konnect: binding, accepting and checking peers on a Unix" +
            " domain socket or a Windows named pipe, and serving HTTP/1.1 over it through a Ktor server " +
            "engine, and the tasks that close the server and drain the engine in a shutdown of Knot."
    }
}

dependencies {
    commonMainApi(project(":konnect-ipc:konnect-ipc-core"))
    commonMainApi(libs.ktor.server.core)
    commonMainApi(libs.kotlinx.io.core)
    commonMainApi(libs.knot.shutdown)
    commonMainImplementation(libs.ktor.http.cio)
}

val testConfigurations: Set<String> = setOf("commonUnitTestImplementation", "commonIntegrationTestImplementation")

configurations.matching { configuration -> configuration.name in testConfigurations }.configureEach {
    dependencies.add(project.dependencies.create(libs.kotlinx.coroutines.test.get()))
    dependencies.add(project.dependencies.create(libs.konfetti.testing.get()))
}

configurations.matching { configuration -> configuration.name == "commonUnitTestImplementation" }.configureEach {
    dependencies.add(project.dependencies.project(mapOf("path" to ":konnect-testing")))
}

val clientConfigurations: Set<String> = setOf("commonIntegrationTestImplementation", "nativeTestImplementation")

configurations.matching { configuration -> configuration.name in clientConfigurations }.configureEach {
    dependencies.add(project.dependencies.project(mapOf("path" to ":konnect-ipc:konnect-ipc-client")))
}
