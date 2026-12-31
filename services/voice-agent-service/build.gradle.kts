dependencies {
    implementation(libs.spring.boot.starter.web)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.data.jdbc)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.bundles.jjwt)
    implementation(libs.postgresql)
    implementation(libs.bundles.flyway)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("voice-call-demo")) {
        include("index.html", "script.js", "style.css")
        into("static")
    }
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir(rootProject.projectDir)
}
