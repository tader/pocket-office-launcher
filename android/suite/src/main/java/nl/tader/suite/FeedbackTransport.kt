package nl.tader.suite

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class FeedbackFailure(val state:String,message:String,val retryAfter:Long=0):Exception(message)
internal interface FeedbackWire {
 val server:String
 fun request(path:String,json:JSONObject?=null,bytes:ByteArray?=null,mime:String="application/json"):JSONObject
}
/** Separate HTTP lane: Feedback uploads/retries cannot queue behind Office or Chat. */
internal class FeedbackTransport(context:Context):FeedbackWire {
 private val settings=context.getSharedPreferences("chat-server",0).all.toMap()
 override val server=(settings["url"] as? String)?:""
 private fun token():String {
  if(server.isEmpty()||settings["token"]==null)throw FeedbackFailure("unconfigured","Server not configured")
  try {
   val key=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}.getKey("pocket-server",null) as SecretKey
   val cipher=Cipher.getInstance("AES/GCM/NoPadding")
   cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,Base64.decode(settings["iv"] as String,2)))
   return String(cipher.doFinal(Base64.decode(settings["token"] as String,2)),Charsets.UTF_8)
  }catch(e:Exception){throw FeedbackFailure("auth",e.message?:"Credentials unavailable")}
 }
 fun downloadRelease(version:Long,destination:java.io.File,size:Long,expected:String){
  require(version>0 && size in 4..(64L*1024*1024) && expected.matches(Regex("[0-9a-f]{64}"))){"Invalid release metadata"}
  val conn=URL(server+"/v1/releases/$version/apk").openConnection() as HttpURLConnection
  try{
   conn.instanceFollowRedirects=false;conn.connectTimeout=10000;conn.readTimeout=30000;conn.setRequestProperty("Authorization","Bearer ${token()}")
   if(conn.responseCode!=200)throw FeedbackFailure("server","HTTP ${conn.responseCode}")
   val length=conn.getHeaderField("Content-Length")?.toLongOrNull();if(length!=null&&length!=size)throw FeedbackFailure("processing","Release size mismatch")
   val hash=java.security.MessageDigest.getInstance("SHA-256");var count=0L
   conn.inputStream.use{input->destination.outputStream().use{output->val bytes=ByteArray(16384);while(true){val n=input.read(bytes);if(n<0)break;count+=n;if(count>size)throw FeedbackFailure("processing","Release too large");hash.update(bytes,0,n);output.write(bytes,0,n)};output.fd.sync()}}
   val actual=hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
   if(count!=size||actual!=expected)throw FeedbackFailure("processing","Release checksum mismatch")
  }catch(e:Exception){destination.delete();throw e}finally{conn.disconnect()}
 }
 override fun request(path:String,json:JSONObject?,bytes:ByteArray?,mime:String):JSONObject {
  val credential=token();val conn=URL(server+path).openConnection() as HttpURLConnection
  try {
   conn.instanceFollowRedirects=false;conn.connectTimeout=10000;conn.readTimeout=30000
   conn.setRequestProperty("Authorization","Bearer $credential")
   val body=bytes?:json?.toString()?.toByteArray(Charsets.UTF_8)
   if(body!=null){conn.requestMethod="POST";conn.doOutput=true;conn.setRequestProperty("Content-Type",mime);conn.setFixedLengthStreamingMode(body.size);conn.outputStream.use{it.write(body)}}
   val code=conn.responseCode
   if(code !in 200..299){val state=when(code){401,403->"auth";404,405,501->"unsupported";429,503->"backoff";else->"server"};val retry=conn.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000)?:0;throw FeedbackFailure(state,"HTTP $code",retry)}
   val raw=conn.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val chunk=ByteArray(8192);while(true){val n=input.read(chunk);if(n<0)break;require(out.size()+n<=8*1024*1024){"Feedback response too large"};out.write(chunk,0,n)};out.toString("UTF-8")}
   return try{JSONObject(raw)}catch(e:Exception){throw FeedbackFailure("processing",e.message?:"Invalid Feedback response")}
  }catch(e:FeedbackFailure){throw e}catch(e:java.io.IOException){throw FeedbackFailure("offline",e.message?:"Offline")}finally{conn.disconnect()}
 }
}
