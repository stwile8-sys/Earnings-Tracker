package app.earnings.tracker

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Запись о доходе. cat: work — заработок, tips — чаевые, other — прочее. */
data class Entry(val id: Long, val day: Long, val amount: Long, val note: String, val cat: String = "work") {
    val date: LocalDate get() = LocalDate.ofEpochDay(day)
}

/** Сколько денег было на руках в выбранный день. */
data class Balance(val id: Long, val day: Long, val amount: Long)

private fun Entry.toJson(): JSONObject =
    JSONObject().put("id", id).put("day", day).put("amount", amount).put("note", note).put("cat", cat)

private fun JSONObject.toEntry(): Entry {
    val c = optString("cat", "work")
    return Entry(getLong("id"), getLong("day"), getLong("amount"), optString("note", ""), if (CATS.any { it.id == c }) c else "work")
}

private fun Balance.toJson(): JSONObject = JSONObject().put("id", id).put("day", day).put("amount", amount)

private fun JSONObject.toBalance(): Balance = Balance(getLong("id"), getLong("day"), getLong("amount"))

/** Хранилище: записи и суммы «на руках» — JSON в SharedPreferences, списки обновляют экран сами. */
class Store(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("earnings", Context.MODE_PRIVATE)

    val entries = mutableStateListOf<Entry>()
    val balances = mutableStateListOf<Balance>()

    init {
        val arr = JSONArray(prefs.getString("data", "[]") ?: "[]")
        for (i in 0 until arr.length()) entries.add(arr.getJSONObject(i).toEntry())
        val bal = JSONArray(prefs.getString("balances", "[]") ?: "[]")
        for (i in 0 until bal.length()) balances.add(bal.getJSONObject(i).toBalance())
    }

    private fun entriesJson(): JSONArray {
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        return arr
    }

    private fun balancesJson(): JSONArray {
        val arr = JSONArray()
        balances.forEach { arr.put(it.toJson()) }
        return arr
    }

    private fun save() {
        prefs.edit().putString("data", entriesJson().toString()).putString("balances", balancesJson().toString()).apply()
    }

    /** Копия всего в файл. Тот же формат, что у HTML-версии. */
    fun exportTo(context: Context, uri: Uri): Boolean = try {
        val text = JSONObject().put("v", 2).put("entries", entriesJson()).put("balances", balancesJson()).toString()
        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        true
    } catch (e: Exception) {
        false
    }

    /** Добавляет данные из файла копии (уже существующие пропускает). Возвращает, сколько добавлено, или -1 при ошибке. */
    fun importFrom(context: Context, uri: Uri): Int = try {
        val text = context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
            ?: throw IllegalStateException()
        val root = text.trim()
        val entriesArr: JSONArray
        var balArr: JSONArray? = null
        if (root.startsWith("[")) {
            entriesArr = JSONArray(root)
        } else {
            val o = JSONObject(root)
            entriesArr = o.optJSONArray("entries") ?: JSONArray()
            balArr = o.optJSONArray("balances")
        }
        var added = 0
        val have = entries.map { it.id }.toMutableSet()
        for (i in 0 until entriesArr.length()) {
            val o = entriesArr.getJSONObject(i)
            if (have.add(o.getLong("id"))) {
                entries.add(o.toEntry())
                added++
            }
        }
        if (balArr != null) {
            val haveB = balances.map { it.id }.toMutableSet()
            for (i in 0 until balArr.length()) {
                val o = balArr.getJSONObject(i)
                if (haveB.add(o.getLong("id"))) {
                    balances.add(o.toBalance())
                    added++
                }
            }
        }
        save()
        added
    } catch (e: Exception) {
        -1
    }

    fun add(date: LocalDate, amount: Long, note: String, cat: String) {
        entries.add(Entry(System.currentTimeMillis(), date.toEpochDay(), amount, note.trim(), cat))
        save()
    }

    fun remove(id: Long) {
        entries.removeAll { it.id == id }
        save()
    }

    fun addBalance(date: LocalDate, amount: Long) {
        balances.add(Balance(System.currentTimeMillis(), date.toEpochDay(), amount))
        save()
    }

    fun removeBalance(id: Long) {
        balances.removeAll { it.id == id }
        save()
    }
}
