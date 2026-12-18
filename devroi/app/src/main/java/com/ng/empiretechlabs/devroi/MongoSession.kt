package com.ng.empiretechlabs.devroi

import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.ReplaceOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bson.Document
import org.bson.types.ObjectId
import java.util.concurrent.TimeUnit

data class DbInfo(val name: String, val sizeOnDisk: Long? = null)
data class CollInfo(val name: String, val type: String = "collection")
data class DocRow(val id: String, val preview: String, val json: String)

/**
 * Thin wrapper around the sync MongoDB driver. All public methods hop to [Dispatchers.IO].
 */
class MongoSession {
    @Volatile private var client: MongoClient? = null
    @Volatile var uri: String? = null
        private set

    val isConnected: Boolean get() = client != null

    suspend fun connect(uri: String) = withContext(Dispatchers.IO) {
        disconnectLocked()
        val trimmed = uri.trim().replace("\n", "").replace("\r", "")
        require(trimmed.startsWith("mongodb://") || trimmed.startsWith("mongodb+srv://")) {
            "URI must start with mongodb:// or mongodb+srv://"
        }
        var created: MongoClient? = null
        try {
            val settings = MongoClientSettings.builder()
                .applyConnectionString(ConnectionString(trimmed))
                // Android has no JNDI — required for mongodb+srv:// (Atlas).
                .dnsClient(AndroidDns.client())
                .applyToSocketSettings {
                    it.connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
                }
                .applyToClusterSettings {
                    it.serverSelectionTimeout(20, TimeUnit.SECONDS)
                }
                .build()
            created = MongoClients.create(settings)
            // Force a round-trip so a bad URI fails here, not on first browse.
            created.listDatabaseNames().first()
            client = created
            created = null
            this@MongoSession.uri = trimmed
        } finally {
            runCatching { created?.close() }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) { disconnectLocked() }

    private fun disconnectLocked() {
        runCatching { client?.close() }
        client = null
        uri = null
    }

    suspend fun databases(includeSystem: Boolean): List<DbInfo> = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        c.listDatabases().into(mutableListOf<Document>()).map { doc ->
            DbInfo(doc.getString("name"), doc.get("sizeOnDisk")?.let { (it as? Number)?.toLong() })
        }.filter { includeSystem || !isSystemDb(it.name) }.sortedBy { it.name.lowercase() }
    }

    suspend fun collections(db: String): List<CollInfo> = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        c.getDatabase(db).listCollections().into(mutableListOf<Document>()).map { doc ->
            CollInfo(doc.getString("name"), doc.getString("type") ?: "collection")
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun count(db: String, coll: String, filterJson: String?): Long = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        val filter = parseFilter(filterJson)
        if (filter == null) c.getDatabase(db).getCollection(coll).countDocuments()
        else c.getDatabase(db).getCollection(coll).countDocuments(filter)
    }

    suspend fun documents(
        db: String,
        coll: String,
        filterJson: String?,
        skip: Int,
        limit: Int,
    ): List<DocRow> = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        val filter = parseFilter(filterJson)
        val find = c.getDatabase(db).getCollection(coll).find()
        val cursor = if (filter != null) find.filter(filter) else find
        cursor.skip(skip).limit(limit).into(mutableListOf()).map { doc ->
            val id = docId(doc)
            DocRow(id, preview(doc), doc.toJson())
        }
    }

    suspend fun indexes(db: String, coll: String): List<String> = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        c.getDatabase(db).getCollection(coll).listIndexes().into(mutableListOf()).map { it.toJson() }
    }

    suspend fun replaceOrInsert(db: String, coll: String, json: String): String = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        val doc = Document.parse(json)
        val id = doc["_id"]
        val collection = c.getDatabase(db).getCollection(coll)
        if (id != null) {
            collection.replaceOne(Filters.eq("_id", id), doc, ReplaceOptions().upsert(true))
            id.toString()
        } else {
            val r = collection.insertOne(doc)
            r.insertedId?.asObjectId()?.value?.toHexString() ?: docId(doc)
        }
    }

    suspend fun delete(db: String, coll: String, json: String) = withContext(Dispatchers.IO) {
        val c = client ?: error("Not connected")
        val doc = Document.parse(json)
        val id = doc["_id"] ?: error("Document has no _id")
        c.getDatabase(db).getCollection(coll).deleteOne(Filters.eq("_id", id))
    }

    private fun parseFilter(raw: String?): Document? {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return null
        return Document.parse(t)
    }

    private fun docId(doc: Document): String = when (val id = doc["_id"]) {
        is ObjectId -> id.toHexString()
        null -> "(no _id)"
        else -> id.toString()
    }

    private fun preview(doc: Document): String {
        val copy = Document(doc)
        copy.remove("_id")
        val s = copy.toJson()
        return if (s.length <= 120) s else s.take(117) + "…"
    }

    private fun isSystemDb(name: String) =
        name == "admin" || name == "local" || name == "config"
}
