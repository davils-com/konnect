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
    base
    id("konnect.base")
}

val securityPolicyCheck: TaskProvider<Task> = tasks.register("securityPolicyCheck") {
    val policy = layout.projectDirectory.file("SECURITY.md").asFile
    val line = providers.gradleProperty("version").map { version -> version.substringBeforeLast('.') + ".x" }
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks that the security policy names the release line of this version as supported."
    inputs.file(policy).withPropertyName("policy").withPathSensitivity(PathSensitivity.NONE)
    inputs.property("line", line)
    doLast {
        val supported = Regex("\\| *${Regex.escape(line.get())} *\\| *Yes *\\|")
        check(policy.readLines().any(supported::matches)) {
            "SECURITY.md does not name ${line.get()} as supported; update its table before a release"
        }
    }
}

tasks.named("check") {
    dependsOn(securityPolicyCheck)
}
