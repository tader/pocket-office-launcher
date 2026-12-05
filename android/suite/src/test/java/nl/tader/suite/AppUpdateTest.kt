package nl.tader.suite

import org.junit.Assert.*
import org.junit.Test

class AppUpdateTest {
 @Test fun updateRequiresMatchingPackageVersionAndSigner(){
  val trusted=setOf("certificate")
  fun accepts(pkg:String="nl.tader.pocketoffice",version:Long=2,signers:Set<String> = trusted,expected:Long=2)=
   AppUpdate.trustedRelease("nl.tader.pocketoffice",1,trusted,pkg,version,signers,expected)
  assertTrue(accepts());assertFalse(accepts(pkg="other"));assertFalse(accepts(version=1,expected=1))
  assertFalse(accepts(version=3));assertFalse(accepts(signers=setOf("different")));assertFalse(accepts(signers=emptySet()))
  assertFalse(AppUpdate.trustedRelease("nl.tader.pocketoffice",1,emptySet(),"nl.tader.pocketoffice",2,emptySet(),2))
 }
}
