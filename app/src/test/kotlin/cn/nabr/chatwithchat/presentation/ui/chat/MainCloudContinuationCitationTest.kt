package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatSourceQuote
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import cn.nabr.chatwithchat.data.cloud.CloudMemoryQuestionAnswer
import cn.nabr.chatwithchat.data.cloud.CloudMemorySelection
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MainCloudContinuationCitationTest {
    private val selected=CloudMemorySelection("grant-a","source-a")
    private val ref=CloudChatSourceRef("source-a","run-a","user",7)
    private val answer=CloudMemoryQuestionAnswer("grant-a","model text",ref)
    private val original=CloudChatSourceQuote(ref,"  合成用户原话 42.75\n🟦  ")

    @Test fun onlyMatchingUserReferenceCanBeReadAndExactTextSurvives() = runBlocking<Unit> {
        val steps=mutableListOf<String>()
        val actual=readContinuationCitation(selected,answer,{true},{steps+="grant";selected},{
            assertEquals(ref,it)
            steps+="quote"
            original
        })
        assertEquals(listOf("grant","quote","grant"),steps)
        assertEquals(original,actual)
        assertNotEquals(answer.answer,actual?.text)
    }

    @Test fun noOrMismatchedSourceDoesNotQueryAnything() = runBlocking<Unit> {
        for(bad in listOf(answer.copy(source=null),answer.copy(grantId="old"),
            answer.copy(source=ref.copy(threadId="other")),answer.copy(source=ref.copy(role="assistant")))){
            assertNull(continuationCitation(selected,bad))
            assertNull(readContinuationCitation(selected,bad,{true},{error("queried grant")},{error("read quote")}))
        }
    }

    @Test fun revokedBeforeFetchAndPanelChangeBeforeFetchDoNotRead() = runBlocking<Unit> {
        assertNull(readContinuationCitation(selected,answer,{true},{null},{error("read revoked quote")}))
        var current=true
        assertNull(readContinuationCitation(selected,answer,{current},{current=false;selected},{error("read stale quote")}))
    }

    @Test fun revokedAfterFetchAndMismatchedOrStaleRepliesAreNotProjected() = runBlocking<Unit> {
        var checks=0
        assertNull(readContinuationCitation(selected,answer,{true},{if(++checks==1)selected else null},{original}))
        assertEquals(2,checks)
        checks=0
        assertNull(readContinuationCitation(selected,answer,{true},{checks++;selected},{
            original.copy(source=ref.copy(revision=6))
        }))
        assertEquals(1,checks)
        var current=true
        assertNull(readContinuationCitation(selected,answer,{current},{selected},{current=false;original}))
    }

    @Test fun quoteTransportFailureDoesNotRunAnyFallback() = runBlocking<Unit> {
        var reads=0
        try {
            readContinuationCitation(selected,answer,{true},{selected},{reads++;throw IOException("synthetic")})
            fail("expected transport error")
        } catch (_: IOException) {
            assertEquals(1,reads)
        }
    }
}
