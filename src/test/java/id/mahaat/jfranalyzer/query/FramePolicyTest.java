package id.mahaat.jfranalyzer.query;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FramePolicyTest {

    @Test
    void appDropsJdkAndLibrariesUnlessIncluded() {
        FramePolicy app = FramePolicy.parse(null, null, null);
        assertFalse(app.keep("java.lang.String"));
        assertFalse(app.keep("sun.security.ssl.SSLSocket"));
        assertFalse(app.keep("[Lsun.security.ssl.SSLSocket;"));
        assertFalse(app.keep("kotlin.coroutines.Continuation"));
        assertFalse(app.keep("kotlinx.coroutines.BuildersKt"));
        assertFalse(app.keep("okhttp3.OkHttpClient"));
        assertFalse(app.keep("okio.Buffer"));
        assertFalse(app.keep("io.ktor.client.HttpClient"));
        assertFalse(app.keep("org.sqlite.core.DB"));
        assertTrue(app.keep("id.mahaat.PerformanceResource"));

        FramePolicy included = FramePolicy.parse("app", "sun.security", "org.krost.extra");
        assertTrue(included.keep("sun.security.ssl.SSLSocket"));
        assertFalse(included.keep("java.lang.String"));
        assertFalse(included.keep("org.krost.extra.Worker"));
        assertTrue(included.keep("org.krost.unidrive.StateDatabase"));
    }

    @Test
    void allKeepsJdkFramesUnlessExcluded() {
        FramePolicy all = FramePolicy.parse("all", null, null);
        assertTrue(all.keep("java.lang.String"));
        assertTrue(all.keep("sun.security.ssl.SSLSocket"));
        FramePolicy excluded = FramePolicy.parse("ALL", null, "java.lang");
        assertFalse(excluded.keep("java.lang.String"));
        assertTrue(excluded.keep("sun.security.ssl.SSLSocket"));
        JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                () -> FramePolicy.parse("jdk", null, null));
        assertTrue(exception.getMessage().contains("frames"), exception.getMessage());
    }
}
