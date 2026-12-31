// dayclose-events: Event envelope and event records for cross-service messaging (ADR-0006, §4.5)

dependencies {
    compileOnly(libs.spring.boot.starter.amqp)
    compileOnly(libs.spring.boot.starter.data.jdbc)
    implementation(libs.jackson.databind)
    implementation(libs.jackson.datatype.jsr310)
}
