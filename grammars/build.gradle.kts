plugins { `java-library` }

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
}

dependencies {
    api("io.noties:prism4j:2.0.0")
    annotationProcessor("io.noties:prism4j-bundler:2.0.0")
}
