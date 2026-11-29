package com.sonara.app.data

object SyncConfig {
    const val FIREBASE_API_KEY: String = "AIzaSyC3oRh5Mu8IB9HBEn_pMRQXNwVRfXBX8Pw"

    const val FIREBASE_PROJECT_ID: String = "mixtune-9f676"

    const val GOOGLE_WEB_CLIENT_ID: String = "77242001591-9m242rjalpgpmbl4crk723qiota2pn5s.apps.googleusercontent.com"

    val isConfigured: Boolean
        get() = FIREBASE_API_KEY != "FIREBASE_API_KEY_HERE" &&
            FIREBASE_API_KEY.isNotBlank() &&
            FIREBASE_PROJECT_ID != "FIREBASE_PROJECT_ID_HERE" &&
            FIREBASE_PROJECT_ID.isNotBlank() &&
            GOOGLE_WEB_CLIENT_ID != "GOOGLE_WEB_CLIENT_ID_HERE" &&
            GOOGLE_WEB_CLIENT_ID.isNotBlank()
}
