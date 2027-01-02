package com.olive.app.ui.covers.fitness

import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyPairGenerator
import java.util.UUID

internal fun fitnessTestKeyset(uid: String) =
    KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().let {
        UnlockedAccountKeyset(uid, UUID.randomUUID().toString(), 1, it.public, it.private)
    }
