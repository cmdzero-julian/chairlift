package app.lawnchair.search.algorithms.engine.provider

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.data.ContactInfo
import app.lawnchair.search.algorithms.engine.SearchPermission
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

object ContactsSearchProvider : SearchProvider, SearchPermission {
    override val id: String = "contacts"

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        val prefs = PreferenceManager.getInstance(context)
        val prefs2 = PreferenceManager2.getInstance(context)

        val permissionsGranted = checkPermission(context)
        if (query.isBlank() || !prefs.searchResultPeople.get() || !permissionsGranted) {
            emit(emptyList())
            return@flow
        }

        val maxResults = prefs2.maxPeopleResultCount.firstCached()
        val contactInfoList = findContactsByName(context, query, maxResults)

        val searchResults = contactInfoList.map { contactInfo ->
            SearchResult.Contact(data = contactInfo)
        }
        emit(searchResults)
    }

    override fun checkPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }

    private suspend fun findContactsByName(context: Context, query: String, max: Int): List<ContactInfo> {
        try {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || max <= 0) return emptyList()
            val exceptionHandler = CoroutineExceptionHandler { _, e ->
                Log.e("ContactSearch", "Something went wrong ", e)
            }
            return withContext(Dispatchers.IO + exceptionHandler) {
                val results = ArrayList<ContactInfo>()
                val filterUri = Uri.withAppendedPath(
                    ContactsContract.Contacts.CONTENT_FILTER_URI,
                    Uri.encode(trimmed),
                )
                val projection = arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
                    ContactsContract.Contacts.PHOTO_URI,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER,
                )

                context.contentResolver.query(
                    filterUri,
                    projection,
                    null,
                    null,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC",
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                    val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                    val thumbIdx = cursor.getColumnIndex(ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
                    val photoIdx = cursor.getColumnIndex(ContactsContract.Contacts.PHOTO_URI)
                    val hasPhoneIdx = cursor.getColumnIndex(ContactsContract.Contacts.HAS_PHONE_NUMBER)

                    while (cursor.moveToNext() && results.size < max) {
                        runCatching {
                            val contactId = if (idIdx >= 0) cursor.getString(idIdx) else null
                            val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                            if (contactId.isNullOrBlank() || displayName.isNullOrBlank()) return@runCatching

                            val photoUri = (if (thumbIdx >= 0) cursor.getString(thumbIdx) else null)
                                ?: (if (photoIdx >= 0) cursor.getString(photoIdx) else null)
                                ?: ""
                            val hasPhone = hasPhoneIdx >= 0 && cursor.getInt(hasPhoneIdx) > 0
                            val phoneNumber = if (hasPhone) {
                                lookupPrimaryPhone(context, contactId)
                            } else {
                                ""
                            }

                            results.add(
                                ContactInfo(
                                    contactId = contactId,
                                    name = displayName,
                                    number = phoneNumber,
                                    uri = photoUri,
                                    packages = "",
                                ),
                            )
                        }
                    }
                }
                results
            }
        } catch (e: Exception) {
            Log.e("ContactSearch", "Something went wrong ", e)
            return emptyList()
        }
    }

    private fun lookupPrimaryPhone(context: Context, contactId: String): String {
        return runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
                arrayOf(contactId),
                null,
            )?.use { c ->
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (c.moveToFirst() && numIdx >= 0) c.getString(numIdx).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }
}
