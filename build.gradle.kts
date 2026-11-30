plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

/** Minecraft version the API is compiled against; matches ClaimMe-Server (Paper 1.21.11, Java 21). */
val minecraftVersion = "1.21.11"

/** Root package that every shaded dependency is relocated under. */
val relocationBase = "dev.ninetwofive.basics.libs"

val devServerMemory = providers.gradleProperty("devServerMemory").getOrElse("1G")

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

/**
 * Public APIs of the user's own plugins, copied as source because they are not on a Maven repository:
 * NineTwoFiveBanking 1.0.0 (api module, commit 96f6eaf), NineTwoFivePermissions 1.0.0 (api module, commit f540502)
 * and ClaimMe 1.1.0 (API version 2). The plugin compiles
 * against these copies; the installed plugins provide the classes at runtime. They are never shaded.
 */
val bankingApi: SourceSet = sourceSets.create("bankingApi")
val claimMeApi: SourceSet = sourceSets.create("claimmeApi")
val permissionsApi: SourceSet = sourceSets.create("permissionsApi")

dependencies {
    "bankingApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "bankingApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    "claimmeApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "claimmeApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    "permissionsApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "permissionsApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    compileOnly(bankingApi.output)
    compileOnly(permissionsApi.output)
    compileOnly(claimMeApi.output)
    testImplementation(bankingApi.output)

    // Provided by Paper at runtime. Includes Adventure, MiniMessage and Brigadier.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")

    // Soft dependencies.
    compileOnly("me.clip:placeholderapi:2.11.6")

    // Shaded and relocated. The SQLite and MySQL JDBC drivers ship with Paper.
    implementation("com.zaxxer:HikariCP:6.3.0") {
        exclude(group = "org.slf4j")
    }

    testImplementation("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.47.1.0")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial", "-parameters"))
    }

    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filteringCharset = Charsets.UTF_8.name()
        filesMatching("paper-plugin.yml") {
            expand(props)
        }
    }

    test {
        useJUnitPlatform()
    }

    jar {
        archiveClassifier.set("thin")
    }

    shadowJar {
        archiveClassifier.set("")
        archiveFileName.set("NineTwoFiveBasics-${project.version}.jar")
        relocate("com.zaxxer.hikari", "$relocationBase.hikari")
        mergeServiceFiles()
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runServer {
        minecraftVersion(minecraftVersion)
        jvmArgs("-Xms256M", "-Xmx$devServerMemory")
    }
}
