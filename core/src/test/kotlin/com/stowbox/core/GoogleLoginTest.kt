// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import com.stowbox.core.GoogleLogin.Navigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class GoogleLoginTest {
    @Test
    fun onlyHttpsGoogleHostsCount() {
        assertTrue(GoogleLogin.isGoogleUrl(GoogleLogin.SETUP_URL))
        assertTrue(GoogleLogin.isGoogleUrl("https://www.google.co.uk/x"))
        assertTrue(GoogleLogin.isGoogleUrl("https://accounts.youtube.com/accounts/SetSID"))
        assertFalse(GoogleLogin.isGoogleUrl("http://accounts.google.com/"))
        assertFalse(GoogleLogin.isGoogleUrl("https://google.com.evil.io/"))
        assertFalse(GoogleLogin.isGoogleUrl("https://evilgoogle.com/"))
        assertFalse(GoogleLogin.isGoogleUrl("https://evil.io/?u=https://accounts.google.com"))
    }

    @Test
    fun otherSitesGoToTheBrowserAndOtherSchemesNowhere() {
        assertEquals(Navigation.STAY, GoogleLogin.navigation("https://accounts.google.com/signin"))
        assertEquals(Navigation.BROWSER, GoogleLogin.navigation("https://example.com/help"))
        assertEquals(Navigation.BROWSER, GoogleLogin.navigation("http://accounts.google.com/"))
        assertEquals(Navigation.BLOCK, GoogleLogin.navigation("intent://x#Intent;end"))
        assertEquals(Navigation.BLOCK, GoogleLogin.navigation("javascript:alert(1)"))
    }

    @Test
    fun oauthTokenIsReadFromTheCookieHeader() {
        assertEquals("oauth2_4/ab=c", GoogleLogin.oauthToken("NID=1; oauth_token=oauth2_4/ab=c; SID=2"))
        assertNull(GoogleLogin.oauthToken("NID=1; my_oauth_token=x"))
        assertNull(GoogleLogin.oauthToken("oauth_token="))
        assertNull(GoogleLogin.oauthToken(""))
    }

    @Test
    fun tokenRequestCarriesTheAccountAndLocale() {
        val fields = GoogleLogin.tokenRequest("user+tag@gmail.com", "oauth2_4/x", Locale.UK)
        assertEquals("user+tag@gmail.com", fields["Email"])
        assertEquals("oauth2_4/x", fields["Token"])
        assertEquals("en-GB", fields["lang"])
        assertEquals("gb", fields["device_country"])
        assertEquals("ac2dm", fields["service"])
    }

    @Test
    fun responseKeepsEqualsSignsInValues() {
        val reply = GoogleLogin.parseResponse("Token=aas_et/AB==\nEmail=a@b.c\nservices=hist\n")
        assertEquals("aas_et/AB==", reply["Token"])
        assertEquals("a@b.c", reply["Email"])
        assertEquals("BadAuthentication", GoogleLogin.parseResponse("Error=BadAuthentication")["Error"])
    }

    @Test
    fun pageEmailUnwrapsTheJavaScriptString() {
        assertEquals("a@b.c", GoogleLogin.pageEmail("\"a@b.c\""))
        assertEquals("", GoogleLogin.pageEmail("null"))
        assertEquals("", GoogleLogin.pageEmail(null))
    }
}
