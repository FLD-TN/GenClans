version = "0.1.0"

plugins {
    `java-library`
    `maven-publish`
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
}

java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "com.dex"
            artifactId = "genclans-api"
            version = project.version.toString()
            from(components["java"])
            pom {
                name.set("GenClans API")
                description.set("Public API of the GenClans plugin (clans, relations, clan points)")
            }
        }
    }
}
