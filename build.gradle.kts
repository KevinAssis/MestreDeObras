import groovy.json.JsonSlurper

plugins { java }

group = "dev.buildmcp"
version = (JsonSlurper().parse(file("src/main/resources/manifest.json")) as Map<*, *>)["Version"].toString()
java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }

val serverJar = providers.gradleProperty("hytaleServerJar")
    .orElse(providers.environmentVariable("HYTALE_SERVER_JAR")).map { file(it) }
dependencies { compileOnly(files(serverJar)) }

tasks.compileJava {
    options.encoding = "UTF-8"
    doFirst { check(serverJar.orNull?.isFile == true) { "Informe HYTALE_SERVER_JAR ou -PhytaleServerJar." } }
}
