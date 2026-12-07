pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") { content { includeGroup("com.github.termux.termux-app") } } } }
rootProject.name = "PocketOfficeLauncher"
include(":agenda")
project(":agenda").projectDir = file("../../pocket-office-agenda/android/agenda")
include(":bridge")
project(":bridge").projectDir = file("../../pocket-office-core/android/bridge")
include(":browser")
project(":browser").projectDir = file("../../pocket-office-browser/android/browser")
for (component in listOf("agent", "network", "handoff")) {
 include(":$component")
 project(":$component").projectDir=file("../../pocket-office-chat/android/$component")
}
// Legacy native Chat fixtures are test-only; the Core APK has no human Chat dependency.
include(":chat")
project(":chat").projectDir=file("../../pocket-office-chat/android/chat")
include(":email")
project(":email").projectDir = file("../../pocket-office-email/android/email")
include(":memo")
project(":memo").projectDir = file("../../pocket-office-memo/android/memo")
include(":mines")
project(":mines").projectDir = file("../../pocket-office-mines/android/mines")
include(":sheet")
project(":sheet").projectDir = file("../../pocket-office-sheet/android/sheet")
include(":ssh")
project(":ssh").projectDir = file("../../pocket-office-ssh/android/ssh")
include(":suite")
project(":suite").projectDir = file("suite")
include(":system")
project(":system").projectDir = file("../../pocket-office-system/android/system")
include(":toolkit")
project(":toolkit").projectDir = file("../../pocket-office-toolkit/android/toolkit")
include(":word")
project(":word").projectDir = file("../../pocket-office-word/android/word")

include(":freecell")
project(":freecell").projectDir = file("../../pocket-office-freecell/android/freecell")

rootProject.children.forEach { module ->
    require(module.projectDir.resolve("build.gradle.kts").isFile) {
        "Missing Pocket Office component: ${module.projectDir}. Clone the sibling repositories listed in README.md."
    }
}
