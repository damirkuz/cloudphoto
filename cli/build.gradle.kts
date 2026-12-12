plugins { application }
dependencies {
    implementation(project(":core"))
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
}
application {
    applicationName = "cloudphoto"
    mainClass.set("cloudphoto.CliKt")
}
