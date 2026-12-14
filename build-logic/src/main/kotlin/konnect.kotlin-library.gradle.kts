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
    id("org.jetbrains.kotlin.multiplatform")
    id("konnect.base")
    id("konnect.dependency-locking")
    id("konnect.git-hooks")
    id("konnect.trivy")
    id("konnect.assurance")
    id("konnect.platform")
    id("konnect.web-platform")
    id("konnect.web-tools")
    id("konnect.testing")
    id("konnect.detekt")
    id("konnect.coverage")
    id("konnect.api-validation")
    id("konnect.docs")
    id("konnect.publish")
    id("konnect.archives")
    id("konnect.tool-classpaths")
}

kreate {
    assurance {
        advisories {
            configurations = setOf(
                "jvmCompileClasspath",
                "jvmRuntimeClasspath",
                "jvmUnitTestCompileClasspath",
                "jvmUnitTestRuntimeClasspath",
                "linuxX64CompileKlibraries",
                "linuxX64TestCompileKlibraries",
                "macosArm64CompileKlibraries",
                "macosArm64TestCompileKlibraries",
                "mingwX64CompileKlibraries",
                "mingwX64TestCompileKlibraries",
                "wasmJsCompileClasspath",
                "wasmJsRuntimeClasspath",
                "wasmJsTestCompileClasspath",
                "wasmJsTestRuntimeClasspath",
            )
        }
    }
}
