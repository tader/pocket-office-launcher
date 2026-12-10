package nl.tader.suite

import nl.tader.agent.AgentSource
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[27])
class ContextMentionTest {
 private fun source(id:String,label:String,profile:String,canSend:Boolean=true)=AgentSource(id,label,profile,"c","b",true,canSend,JSONObject().put("transport","hermes-rest-v1"))
 private val sources=listOf(source("1","Assistent","default"),source("2","Coder","coder"),source("3","Code review","review"),source("4","Jira","jira",canSend=false))
 @Test fun exactNameWinsOverPrefix(){assertEquals("2",contextMentionTarget(sources,"coder")?.id)}
 @Test fun uniquePrefixAndProfileIdMatch(){assertEquals("1",contextMentionTarget(sources,"ass")?.id);assertEquals("3",contextMentionTarget(sources,"review")?.id);assertEquals("3",contextMentionTarget(sources,"codereview")?.id)}
 @Test fun ambiguousOrReadOnlyMatchesNothing(){assertNull(contextMentionTarget(sources,"cod"));assertNull(contextMentionTarget(sources,"jira"));assertNull(contextMentionTarget(sources,""))}
}
