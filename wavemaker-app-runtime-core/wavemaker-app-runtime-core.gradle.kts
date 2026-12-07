plugins {
    `java-library-maven-publish`
}

group ="ai.wavemaker.runtime"

val loggingCapabilityConfiguration = configurations.create("loggingCapabilityConfiguration")
// Core's runtime classpath plus runtime-db. Core does not depend on runtime-db, so it is added only here, for
// runtimeLibDependencies and app-runtime-dependencies.txt.
val runtimeDependencies = configurations.create("runtimeDependencies") {
    isCanBeConsumed = false
    extendsFrom(configurations.runtimeClasspath.get())
}
val runtimeLibDependencies = configurations.create("runtimeLibDependencies") {
    extendsFrom(loggingCapabilityConfiguration, runtimeDependencies)
}

dependencies {
    implementation(enforcedPlatform(appDependenciesLibs.boms.slf4j.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.springFramework.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.springSecurity.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.springData.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.springSession.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.log4j.get().toString()))
    implementation(enforcedPlatform(appDependenciesLibs.boms.jackson.get().toString()))
    implementation(projects.wavemakerCommonsUtil)
    implementation(projects.wavemakerAppRuntimeCommons)
    implementation(projects.wavemakerAppRuntimePrefab)
    implementation(projects.wavemakerAppRuntimeRest)
    implementation(projects.wavemakerAppRuntimeDbApi)
    implementation(projects.wavemakerAppRuntimeConnectorApi)
    implementation(projects.wavemakerToolsApidocsCore)
    implementation(projects.wavemakerAppModels)
    implementation(appDependenciesLibs.commons.collections4)
    implementation(appDependenciesLibs.commons.text)
    implementation(appDependenciesLibs.guava)
    implementation(appDependenciesLibs.spring.boot)
    implementation(appDependenciesLibs.spring.bootJdbc)
    implementation(appDependenciesLibs.spring.webmvc)
    implementation(appDependenciesLibs.spring.data.commons)
    implementation(appDependenciesLibs.spring.security.access)
    implementation(appDependenciesLibs.spring.security.config)
    implementation(appDependenciesLibs.spring.security.core)
    implementation(appDependenciesLibs.spring.security.web)
    implementation(appDependenciesLibs.spring.session.core)
    implementation(appDependenciesLibs.hibernate.validator)
    implementation(appDependenciesLibs.jackson.dataformat.yaml)
    implementation(appDependenciesLibs.apache.httpclient)
    implementation(appDependenciesLibs.tika.core)
    compileOnly(appDependenciesLibs.opensaml.saml.impl)
    compileOnly(appDependenciesLibs.opensaml.core)
    compileOnly(appDependenciesLibs.opensaml.api)
    implementation(appDependenciesLibs.antisamy) {
        exclude("org.slf4j", "slf4j-simple")
    }
    implementation(appDependenciesLibs.wordnik.swagger.annotations)
    implementation(appDependenciesLibs.jakarta.annotation.api)
    compileOnly(appDependenciesLibs.jakarta.servlet.api)
    testImplementation(appDependenciesLibs.jakarta.servlet.api)
    testImplementation(appDependenciesLibs.test.mockito.core)
    testImplementation(appDependenciesLibs.test.spring.test)
    testImplementation(appDependenciesLibs.spring.security.saml2.service.provider)
    testImplementation(appDependenciesLibs.spring.security.oauth2.resource.server)
    testImplementation(appDependenciesLibs.opensaml.saml.impl)
    testImplementation(appDependenciesLibs.spring.security.oauth2.client)
    testImplementation(appDependenciesLibs.spring.security.oauth2.jose)
    testImplementation(appDependenciesLibs.spring.security.oauth2.resource.server)
    compileOnly(appDependenciesLibs.spring.contextSupport)
    compileOnly(appDependenciesLibs.spring.security.cas)
    compileOnly(appDependenciesLibs.spring.security.ldap)
    compileOnly(appDependenciesLibs.spring.security.oauth2.client)
    compileOnly(appDependenciesLibs.spring.security.oauth2.jose)
    compileOnly(appDependenciesLibs.spring.security.oauth2.resource.server)
    compileOnly(appDependenciesLibs.spring.security.saml2.service.provider)
    compileOnly(appDependenciesLibs.spring.session.jdbc)
    compileOnly(appDependenciesLibs.mongodb.driver.sync)
    compileOnly(appDependenciesLibs.mongodb.spring.session)
    compileOnly(appDependenciesLibs.spring.session.data.redis)
    implementation(appDependenciesLibs.jakarta.xml.bind.api) {
        because("Used for getting jakarta xml bind packages, but previously javax bind api used to be loaded in app runtime core")
    }
    //Logging related dependencies
    implementation(appDependenciesLibs.slf4j.api)
    implementation(appDependenciesLibs.log4j.core)
    loggingCapabilityConfiguration(appDependenciesLibs.log4j.slf4j.impl)

    runtimeDependencies(projects.wavemakerAppRuntimeDb)

    //runtime dependencies lib
    runtimeLibDependencies(projects.wavemakerAppRuntimeCore)
}

tasks {
    processResources {
        inputs.files(runtimeDependencies.files)
        val resourcesDir : File = sourceSets.main.get().output.resourcesDir!!
        doLast {
            var content = ""
            runtimeDependencies.resolvedConfiguration.resolvedArtifacts.forEach {
                content+=it.moduleVersion.toString()+"\n"
            }
            resourcesDir.mkdirs()
            File(resourcesDir, "app-runtime-dependencies.txt").writeText(content)
        }
        // Added these below task dependencies as the processResources depends on those too be finished first
        // TODO need to remove the generation of app-runtime-dependencies.txt file, need to solve the use case in a better way
        dependsOn(":wavemaker-commons-util:jar")
        dependsOn(":wavemaker-app-models:jar")
        dependsOn(":wavemaker-app-runtime-commons:jar")
        dependsOn(":wavemaker-app-runtime-prefab:jar")
        dependsOn(":wavemaker-app-runtime-db:jar")
        dependsOn(":wavemaker-app-runtime-db-api:jar")
        dependsOn(":wavemaker-app-runtime-db-core:jar")
        dependsOn(":wavemaker-app-runtime-rest:jar")
        dependsOn(":wavemaker-tools-apidocs-core:jar")
        dependsOn(":wavemaker-app-runtime-connector-api:jar")
    }
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit.get())
        }
    }
}

javaLibraryMavenPublish {
    scmUrl="git:https://github.com/wavemaker/wavemaker-app-runtime-services.git"
    scopeMapping.get("compile")?.add(loggingCapabilityConfiguration.name)
}