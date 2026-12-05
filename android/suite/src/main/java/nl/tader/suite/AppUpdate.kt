package nl.tader.suite

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import nl.tader.toolkit.*
import java.io.File
import java.util.concurrent.Executors

/** A release is untrusted until its bytes, package, version and signer match. */
internal object AppUpdate {
 private val worker=Executors.newSingleThreadExecutor()
 private fun message(nl:String,en:String)=UiStyle.label(en,nl)
 fun show(context:Context){
  val host=context as? Activity?:return
  EpocDialogBuilder(host).titleUi(message("App bijwerken","App update")).messageUi(message("Controleer of de server een nieuwe versie heeft.","Check whether the server has a new version.")).negativeUi(message("Sluiten","Close"),null).positiveUi(message("Controleren","Check")){_,_->check(host)}.showUi()
 }
 private fun check(host:Activity){
  val progress=EpocDialogBuilder(host).titleUi(message("App bijwerken","App update")).messageUi(message("Controleren en downloaden…","Checking and downloading…")).negativeUi(message("Sluiten","Close"),null).showUi()
  val cancelled=java.util.concurrent.atomic.AtomicBoolean(false);progress.setOnDismissListener{cancelled.set(true)}
  worker.execute{
   var file:File?=null
   try{
    val transport=FeedbackTransport(host.applicationContext);val metadata=transport.request("/v1/releases/latest").optJSONObject("release")
    if(metadata==null){host.runOnUiThread{val show=!cancelled.get();progress.dismiss();if(show)inform(host,message("Er is nog geen update beschikbaar.","No update is available yet."))};return@execute}
    val version=metadata.getLong("versionCode");val installed=host.packageManager.getPackageInfo(host.packageName,0);val installedVersion=version(installed)
    if(version<=installedVersion){host.runOnUiThread{val show=!cancelled.get();progress.dismiss();if(show)inform(host,message("Pocket Office is actueel.","Pocket Office is up to date."))};return@execute}
    val name=metadata.getString("versionName").take(100);val size=metadata.getLong("size");val checksum=metadata.getString("sha256")
    val directory=File(host.cacheDir,"updates");check(directory.mkdirs()||directory.isDirectory);file=File.createTempFile("release-",".apk",directory)
    transport.downloadRelease(version,file,size,checksum)
    val currentServer=host.getSharedPreferences("chat-server",0).getString("url","")?:"";check(currentServer==transport.server){"Server changed"}
    validateArchive(host,file,version)
    val ready=File(directory,"pocket-update.apk");check(file.renameTo(ready)){"Could not prepare update"};file=null
    host.runOnUiThread{val show=!cancelled.get();progress.dismiss();if(!show||host.isFinishing||host.isDestroyed){ready.delete();return@runOnUiThread};EpocDialogBuilder(host).titleUi(message("Update beschikbaar","Update available")).messageUi(message("Versie $name is gecontroleerd. Android vraagt daarna om de installatie te bevestigen.","Version $name has been checked. Android will ask you to confirm installation.")).negativeUi(message("Later","Later")){_,_->ready.delete()}.positiveUi(message("Installeren","Install")){_,_->install(host,ready)}.showUi()}
   }catch(e:Exception){file?.delete();host.runOnUiThread{val show=!cancelled.get();progress.dismiss();if(show&&!host.isFinishing&&!host.isDestroyed)inform(host,message("Update controleren mislukt. Controleer de server en probeer opnieuw.","Could not check the update. Check the server and try again."))}}
  }
 }
 private fun inform(host:Activity,text:String){if(!host.isFinishing&&!host.isDestroyed)EpocDialogBuilder(host).titleUi(message("App bijwerken","App update")).messageUi(text).negativeUi(message("Sluiten","Close"),null).showUi()}
 @Suppress("DEPRECATION") private fun version(info:PackageInfo):Long=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
 @Suppress("DEPRECATION") private fun signatures(info:PackageInfo):Set<String>{
  val certs=if(Build.VERSION.SDK_INT>=28)info.signingInfo?.apkContentsSigners else info.signatures
  return certs?.map{java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString(""){b->"%02x".format(b.toInt() and 255)}}?.toSet()?:emptySet()
 }
 @Suppress("DEPRECATION") internal fun validateArchive(context:Context,file:File,expectedVersion:Long){
  val pm=context.packageManager;val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
  val candidate=pm.getPackageArchiveInfo(file.absolutePath,flags)?:throw IllegalArgumentException("Invalid APK")
  val current=pm.getPackageInfo(context.packageName,flags)
  require(trustedRelease(context.packageName,version(current),signatures(current),candidate.packageName,version(candidate),signatures(candidate),expectedVersion)){"APK package, version or signer mismatch"}
 }
 internal fun trustedRelease(packageName:String,currentVersion:Long,currentSigners:Set<String>,candidatePackage:String,candidateVersion:Long,candidateSigners:Set<String>,expectedVersion:Long):Boolean=
  packageName==candidatePackage&&candidateVersion==expectedVersion&&candidateVersion>currentVersion&&currentSigners.isNotEmpty()&&candidateSigners==currentSigners
 private fun install(host:Activity,file:File){
  if(Build.VERSION.SDK_INT>=26&&!host.packageManager.canRequestPackageInstalls()){
   EpocDialogBuilder(host).titleUi(message("Installatie toestaan","Allow installation")).messageUi(message("Geef Pocket Office in Android toestemming om updates te installeren. Controleer daarna opnieuw op updates.","Allow Pocket Office to install updates in Android settings, then check again.")).negativeUi(message("Annuleren","Cancel"),null).positiveUi(message("Instellingen","Settings")){_,_->host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+host.packageName)))}.showUi();return
  }
  val uri=Uri.Builder().scheme("content").authority(host.packageName+".updates").appendPath("pocket-update.apk").build()
  try{host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}catch(e:Exception){file.delete();inform(host,message("Android-installatieprogramma niet beschikbaar.","Android installer unavailable."))}
 }
}

/** Exposes only the verified cached update, and only through a temporary URI grant. */
class UpdateFileProvider:ContentProvider(){
 override fun onCreate()=true
 override fun getType(uri:Uri)="application/vnd.android.package-archive"
 override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor{
  require(uri.pathSegments==listOf("pocket-update.apk")&&mode=="r")
  return ParcelFileDescriptor.open(File(requireNotNull(context).cacheDir,"updates/pocket-update.apk"),ParcelFileDescriptor.MODE_READ_ONLY)
 }
 override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor{
  require(uri.pathSegments==listOf("pocket-update.apk"));val columns=projection?:arrayOf(android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE)
  val file=File(requireNotNull(context).cacheDir,"updates/pocket-update.apk")
  return android.database.MatrixCursor(columns).apply{addRow(columns.map{when(it){android.provider.OpenableColumns.DISPLAY_NAME->"pocket-update.apk";android.provider.OpenableColumns.SIZE->file.length();else->null}})}
 }
 override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
 override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
 override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
