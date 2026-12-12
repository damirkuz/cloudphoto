plugins { application }
val ktor = "3.3.3"
dependencies {
    implementation(project(":core"))
    implementation("io.ktor:ktor-server-cio:$ktor")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")
    testImplementation(project(":cli"))
    testImplementation("io.ktor:ktor-server-test-host:$ktor")
}
application { mainClass.set("cloudphoto.ServiceKt") }
