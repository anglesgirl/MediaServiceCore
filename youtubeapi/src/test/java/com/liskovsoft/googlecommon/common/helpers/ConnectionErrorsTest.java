package com.liskovsoft.googlecommon.common.helpers;

import dev.kathttp3.CertificateVerificationException;
import dev.kathttp3.KatHttp3Exception;
import dev.kathttp3.KatHttp3TimeoutPhase;
import dev.kathttp3.QuicTransportException;
import dev.kathttp3.TlsHandshakeException;
import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLHandshakeException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConnectionErrorsTest {
    @Test
    public void eachConnectionFailureIsToldShort() {
        assertEquals(ConnectionErrors.TIMED_OUT, ConnectionErrors.describe(new SocketTimeoutException("timeout")));
        assertEquals(ConnectionErrors.NO_ADDRESS, ConnectionErrors.describe(new UnknownHostException("www.youtube.com")));
        assertEquals(ConnectionErrors.REFUSED, ConnectionErrors.describe(new ConnectException("ECONNREFUSED")));
        assertEquals(ConnectionErrors.UNREACHABLE, ConnectionErrors.describe(new ConnectException("ENETUNREACH (Network is unreachable)")));
        assertEquals(ConnectionErrors.UNREACHABLE, ConnectionErrors.describe(new NoRouteToHostException()));
        assertEquals(ConnectionErrors.TLS_FAILED,
                ConnectionErrors.describe(new SSLHandshakeException("Trust anchor for certification path not found.")));
        assertEquals(ConnectionErrors.BROKEN, ConnectionErrors.describe(new SocketException("Connection reset")));
    }

    /**
     * Wrapped as each layer throws it: OkHttpManager's IllegalStateException, the player's IOException
     */
    @Test
    public void aWrappedOneIsToldByItsCause() {
        assertTrue(ConnectionErrors.isConnectionError(new IllegalStateException("Interrupted OkHttp request",
                new IOException(new ConnectException("ECONNREFUSED")))));
    }

    /**
     * KatHttp3 reports transport failures with explicit H3 error types.
     */
    @Test
    public void aKatHttp3FailureIsToldByItsType() {
        assertEquals(ConnectionErrors.TIMED_OUT, ConnectionErrors.describe(
                new KatHttp3Exception.Timeout(KatHttp3TimeoutPhase.Read)));
        assertEquals(ConnectionErrors.NO_ADDRESS, ConnectionErrors.describe(new KatHttp3Exception.Dns()));
        assertEquals(ConnectionErrors.DISCONNECTED, ConnectionErrors.describe(new KatHttp3Exception.NetworkLost()));
        assertNull(ConnectionErrors.describe(new KatHttp3Exception.Cancelled()));
        assertEquals(ConnectionErrors.TLS_FAILED, ConnectionErrors.describe(new CertificateVerificationException("untrusted")));
        assertEquals(ConnectionErrors.TLS_FAILED, ConnectionErrors.describe(new TlsHandshakeException("handshake failed")));
        assertEquals(ConnectionErrors.BROKEN, ConnectionErrors.describe(new QuicTransportException("QUIC transport failed")));
    }

    /**
     * Cancelled, by the app (an interrupted thread, a closed socket): not the network's
     */
    @Test
    public void aCancelledOneIsntTheConnections() {
        assertNull(ConnectionErrors.describe(new InterruptedIOException("interrupted")));
        assertNull(ConnectionErrors.describe(new SocketException("Socket closed")));
    }

    /**
     * An answer of the server, or what was in it
     */
    @Test
    public void anAnswerIsntTheConnections() {
        assertFalse(ConnectionErrors.isConnectionError(new IllegalStateException("Unexpected token")));
        assertFalse(ConnectionErrors.isConnectionError(new IOException("Response code: 403")));
        assertFalse(ConnectionErrors.isConnectionError(null));
    }
}
