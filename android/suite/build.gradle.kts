plugins { id("com.android.application") }
android { namespace="nl.tader.suite"; compileSdk=36
 defaultConfig { testInstrumentationRunner="nl.tader.suite.ChromeKeyRunner"; minSdk=27; applicationId=when { providers.gradleProperty("memoFixture").isPresent -> "nl.tader.pocketoffice.memoqa"; providers.gradleProperty("contextFixture").isPresent -> "nl.tader.pocketoffice.fixture"; else -> "nl.tader.pocketoffice" }; targetSdk=36; versionCode=providers.gradleProperty("pocketVersionCode").map(String::toInt).getOrElse(1); versionName=providers.gradleProperty("pocketVersionName").getOrElse("0.1.0"); }
 testOptions { unitTests { isIncludeAndroidResources=true } }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
 packaging { resources { excludes+=setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF","META-INF/DEPENDENCIES","META-INF/LICENSE*","META-INF/NOTICE*") } }
 
}
dependencies { androidTestImplementation(project(":chat")); implementation(project(":freecell")); testImplementation("junit:junit:4.13.2");testImplementation("org.robolectric:robolectric:4.17"); implementation(project(":memo")); implementation(project(":browser")); implementation(project(":email")); implementation(project(":ssh")); implementation(project(":mines")); implementation(project(":agent"));implementation(project(":network"));implementation(project(":handoff")); implementation(project(":toolkit"));implementation(project(":bridge"));implementation(project(":system"));implementation(project(":agenda"));implementation(project(":word"));implementation(project(":sheet")); }

// Release credentials are supplied only by the trusted release workflow.
android {
 val signingStore=providers.environmentVariable("POCKET_SIGNING_STORE").orNull
 if(signingStore!=null){
  signingConfigs { create("ciRelease") {
   storeFile=file(signingStore)
   storePassword=providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
   keyAlias=providers.environmentVariable("ANDROID_KEY_ALIAS").get()
   keyPassword=providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
  } }
  buildTypes { getByName("release") { signingConfig=signingConfigs.getByName("ciRelease") } }
 }
}

// Emulator-only, production-package upgrade proof; does not change application behavior.
if (providers.gradleProperty("chatUpgradeCheck").isPresent) {
 android {
  testBuildType="release"
  defaultConfig { testInstrumentationRunner="nl.tader.suite.ChatUpgradeRunner" }
  buildTypes { getByName("release") { signingConfig=signingConfigs.getByName("debug") } }
 }
}

if(providers.gradleProperty("humanBrokerCheck").isPresent){
 android.defaultConfig.testInstrumentationRunner="nl.tader.suite.HumanBrokerSetupRunner"
}
