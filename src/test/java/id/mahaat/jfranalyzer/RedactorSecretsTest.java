package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Address spellings and credentials. Every person, domain and secret here is invented. */
class RedactorSecretsTest {

    @Test
    void redactsPercentEncodedAddress() {
        String redacted = Redactor.redact("D:\\sync\\jane.roe%40example-corp.com\\a.eml");
        assertFalse(redacted.contains("jane.roe"), redacted);
        assertTrue(redacted.contains("${email}"), redacted);
    }

    @Test
    void redactsAtWordAddress() {
        String redacted = Redactor.redact("push-jane.roe_at_example-corp.com started");
        assertFalse(redacted.contains("jane.roe"), redacted);
        assertTrue(redacted.contains("started"), redacted);
    }

    @Test
    void redactsSlugWithMoreTopLevelDomains() {
        for (String tld : new String[] {"xyz", "ru", "club", "online"}) {
            String redacted = Redactor.redact("sync-jane-roe-example-corp-" + tld + "-2 idle");
            assertFalse(redacted.contains("jane"), tld + ": " + redacted);
        }
    }

    @Test
    void redactsKeyValueSecretsAndKeepsTheKey() {
        assertEquals("https://h/v1?api_key=${secret}&user=x", Redactor.redact("https://h/v1?api_key=abc123def456&user=x"));
        assertEquals("password: ${secret}", Redactor.redact("password: hunter2hunter2"));
        assertEquals("{\"token\": \"${secret}\"}", Redactor.redact("{\"token\": \"abcdef123456\"}"));
        assertEquals("-Djavax.net.ssl.trustStorePassword=${secret}",
                Redactor.redact("-Djavax.net.ssl.trustStorePassword=changeit"));
    }

    @Test
    void redactsBearerTokensAndUrlUserInfo() {
        assertEquals("Authorization: Bearer ${secret}", Redactor.redact("Authorization: Bearer abcdefgh12345678"));
        String url = Redactor.redact("jdbc://svc:s3cretpw@db.internal:5432/x");
        assertFalse(url.contains("s3cretpw"), url);
        assertTrue(url.contains("db.internal"), url);
    }

    @Test
    void redactsTokenGluedToItsMarkerWhenItHasADigit() {
        assertEquals("auth-FAKE.TOKEN.${secret}", Redactor.redact("auth-FAKE.TOKEN.4d3c2b1a"));
    }

    @Test
    void redactsCredentialsWithAShapeOfTheirOwn() {
        String aws = "AKIA" + "IOSFODNN7EXAMPLE";
        String github = "ghp_" + "a1".repeat(18);
        String jwt = "eyJ" + "hbGciOiJIUzI1" + "." + "eyJzdWIiOiIxMjM0" + "." + "dBjftJeZ4CVPmB92K27";
        String pem = "-----BEGIN RSA PRIVATE KEY-----\nMIIBOgIBAAJBAKj34GkxFhD90vcNLYLInFEX6Ppy\n-----END RSA PRIVATE KEY-----";
        for (String secret : new String[] {aws, github, jwt, pem}) {
            String redacted = Redactor.redact("value " + secret + " end");
            assertEquals("value ${secret} end", redacted);
        }
    }

    @Test
    void keepsNamesThatOnlyLookLikeSecrets() {
        for (String text : new String[] {
                "JsonToken.START_OBJECT", "value_at_index.length", "built-in", "token.length", "authority=example",
                "java.security.auth.login.config", "maxTokens=100", "Tokenizer=fast", "password-store", "author=jane"}) {
            assertEquals(text, Redactor.redact(text), text);
        }
    }

    @Test
    void redactionIsIdempotentAndKeepsPlaceholders() {
        String once = Redactor.redact("api_key=abc123def456 and jane.roe%40example-corp.com under ${user.home}");
        assertEquals(once, Redactor.redact(once));
        assertTrue(once.contains("${user.home}"), once);
    }
}
