// Nachgebaute Web-Apps nur für die Tests: gleich aufgebaut wie die, die Chrome installiert.
plugins { id("com.android.application") }
android {
    namespace = "org.chromium.webapk.probe"
    compileSdk = 35
    defaultConfig { minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1" }
    flavorDimensions += "web"
    productFlavors {
        create("eins") { dimension = "web"; applicationId = "org.chromium.webapk.probe1"; resValue("string", "name", "Probe Eins"); resValue("string", "short_name", "Probe Eins"); manifestPlaceholders["start"] = "http://localhost:8000/app/" }
        create("zwei") { dimension = "web"; applicationId = "org.chromium.webapk.probe2"; resValue("string", "name", "Probe Zwei"); resValue("string", "short_name", "Probe Zwei"); manifestPlaceholders["start"] = "http://localhost:8000/zwei/" }
    }
    // Nachgebauter Assistent mit denselben Fensternamen wie Gemini
    productFlavors.create("assistent") { dimension = "web"; applicationId = "app.probe.assistent"; resValue("string", "name", "Probe Assistent"); resValue("string", "short_name", "Probe Assistent"); manifestPlaceholders["start"] = "" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
