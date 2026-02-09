package com.menupro.mesadigital.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "auth_prefs")

@Singleton
class AuthDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val TOKEN_KEY = stringPreferencesKey("auth_token")
        private val USER_ID_KEY = stringPreferencesKey("user_id")
        private val USER_NAME_KEY = stringPreferencesKey("user_name")
        private val USER_EMAIL_KEY = stringPreferencesKey("user_email")
        private val USER_PROFILE_KEY = stringPreferencesKey("user_profile")
        private val LOJA_ID_KEY = stringPreferencesKey("loja_id")
    }
    
    // Save auth data after login
    suspend fun saveAuthData(
        token: String,
        userId: String,
        userName: String,
        userEmail: String?,
        userProfile: String,
        lojaId: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[TOKEN_KEY] = token
            prefs[USER_ID_KEY] = userId
            prefs[USER_NAME_KEY] = userName
            prefs[USER_EMAIL_KEY] = userEmail ?: ""
            prefs[USER_PROFILE_KEY] = userProfile
            prefs[LOJA_ID_KEY] = lojaId
        }
    }
    
    // Clear auth data on logout
    suspend fun clearAuthData() {
        context.dataStore.edit { it.clear() }
    }
    
    // Get token flow
    val tokenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[TOKEN_KEY]
    }
    
    // Get token synchronously (for API calls)
    suspend fun getToken(): String? {
        return context.dataStore.data.first()[TOKEN_KEY]
    }
    
    // Check if user is logged in
    val isLoggedIn: Flow<Boolean> = context.dataStore.data.map { prefs ->
        !prefs[TOKEN_KEY].isNullOrBlank()
    }
    
    // Get user profile
    val userProfile: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[USER_PROFILE_KEY]
    }
    
    suspend fun getUserProfile(): String? {
        return context.dataStore.data.first()[USER_PROFILE_KEY]
    }
    
    // Get user name
    val userName: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[USER_NAME_KEY]
    }
    
    suspend fun getUserName(): String? {
        return context.dataStore.data.first()[USER_NAME_KEY]
    }
    
    // Get loja ID
    suspend fun getLojaId(): String? {
        return context.dataStore.data.first()[LOJA_ID_KEY]
    }
}
