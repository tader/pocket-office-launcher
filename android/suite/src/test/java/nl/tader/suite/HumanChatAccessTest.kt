package nl.tader.suite

import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class HumanChatAccessTest {
 private val context get()=RuntimeEnvironment.getApplication() as android.content.Context
 @Test fun changingDestinationWhileConsentIsVisibleCannotGrantTheReplacement(){try{HumanChatAccess.approve(context,"displayed","replacement");fail()}catch(_:IllegalStateException){};try{HumanChatAccess.snapshot(context,"replacement");fail()}catch(_:IllegalStateException){}}
 @Test fun revocationDuringPreflightPreventsDispatchEvenAfterReapproval(){HumanChatAccess.approve(context,"binding","binding");val old=HumanChatAccess.snapshot(context,"binding");HumanChatAccess.revoke(context);HumanChatAccess.approve(context,"binding","binding");var dispatched=false;try{HumanChatAccess.admit(context,old,"binding"){dispatched=true};fail()}catch(_:IllegalStateException){};assertFalse(dispatched);assertNotEquals(old,HumanChatAccess.snapshot(context,"binding"))}
 @Test fun credentialChangeInvalidatesAnOtherwiseApprovedAdmission(){HumanChatAccess.approve(context,"first","first");val grant=HumanChatAccess.snapshot(context,"first");var dispatched=false;try{HumanChatAccess.admit(context,grant,"second"){dispatched=true};fail()}catch(_:IllegalStateException){};assertFalse(dispatched)}
}
