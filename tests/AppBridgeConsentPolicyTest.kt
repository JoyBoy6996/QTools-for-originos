package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class AppBridgeConsentPolicyTest {
 @Test fun consentIsDeterministicAndBoundToInstallation(){
    val identity=AppBridgeConsentIdentity("com.example",10408,"signer",10,20,"/data/app/base.apk",1)
    val token=identity.token()
    assertEquals(64,token.length)
    assertEquals("com.example" to token,AppBridgeConsentPolicy.parse("com.example:"+token))
    assertTrue(AppBridgeConsentPolicy.matches(token,identity.copy().token()))
    listOf(identity.copy(pkg="com.other"),identity.copy(uid=10409),identity.copy(signature="other"),
        identity.copy(installed=11),identity.copy(updated=21),identity.copy(apk="/data/app/new/base.apk"),identity.copy(version=2))
        .forEach{assertFalse(AppBridgeConsentPolicy.matches(token,it.token()))}
 }
 @Test fun malformedAndAmbiguousConsentIsRejected(){
    val token="a".repeat(64)
    assertThrows(IllegalArgumentException::class.java){AppBridgeConsentPolicy.parse("com.example")}
    assertThrows(IllegalArgumentException::class.java){AppBridgeConsentPolicy.parse("com.example:"+token+":junk")}
    assertThrows(IllegalArgumentException::class.java){AppBridgeConsentPolicy.parse("com/other:"+token)}
    assertFalse(AppBridgeConsentPolicy.matches(token,""))
    assertNotEquals(AppBridgeConsentPolicy.fingerprint(listOf("a","bc")),AppBridgeConsentPolicy.fingerprint(listOf("ab","c")))
 }
}
