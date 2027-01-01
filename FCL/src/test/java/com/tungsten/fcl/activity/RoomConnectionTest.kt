package com.tungsten.fcl.activity

import java.net.ConnectException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.*
import org.junit.Test

class RoomConnectionTest {
    @Test fun tlsAndDenialsDoNotRetry() {
        val tls=SongxuRoom.connectionFailure(SSLHandshakeException("sensitive"),null,false)
        assertEquals("tls",tls.stage)
        assertFalse(tls.transient)
        assertFalse(tls.reason.contains("sensitive"))
        assertFalse(SongxuRoom.connectionFailure(null,403,false).transient)
    }
    @Test fun transportErrorsCanRetryBeforeLogin() {
        for (failure in listOf(
            SongxuRoom.connectionFailure(ConnectException(),null,false),
            SongxuRoom.connectionFailure(SocketTimeoutException(),null,false),
            SongxuRoom.connectionFailure(null,503,false),
            SongxuRoom.connectionFailure(null,null,true)
        )) assertTrue(failure.transient)
    }
    @Test fun distinguishHandshakeAndEstablishedSession() {
        assertEquals("handshake",SongxuRoom.connectionFailure(null,null,false).stage)
        assertEquals("closed",SongxuRoom.connectionFailure(null,null,true).stage)
        assertFalse(RoomFailure("房间已满").transient)
    }
}
