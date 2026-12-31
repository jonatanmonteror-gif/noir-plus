package com.noirplus.tv.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.PlayRequest
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Normalizer

private val marks = Regex("\\p{Mn}+")
private fun norm(s: String): String = marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

private val GROUPS = listOf(Kind.MOVIE to "Películas", Kind.SERIES to "Series", Kind.LIVE to "Canales")

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchContent() {
    val src = Repo.source ?: return Message("No hay ninguna lista configurada")
    val nav = LocalNav.current
    val d = LocalDims.current
    val ctx = LocalContext.current
    val prefs = Repo.prefs
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    val fieldFr = remember { FocusRequester() }
    // Buscar un título no puede volver a preparar toda la lista: el índice se guarda mientras no cambien las listas
    val memoKey = "search-${Repo.dataVersion.intValue}-${prefs.profileId}-${prefs.unlocked}"
    var index by remember(memoKey) { mutableStateOf<List<Pair<String, Item>>?>(null) }
    val wantsSearch = query.trim().length >= 2

    LaunchedEffect(wantsSearch, memoKey) {
        if (wantsSearch && index == null) index = withContext(Dispatchers.Default) {
            val all = ArrayList<Item>()
            for (k in Kind.entries) all.addAll(runCatching { src.all(k) }.getOrDefault(emptyList()).filter { prefs.visible(it.kind, it.categoryId) })
            all.map { norm(it.name) to it }
        }
    }

    // Por tipo, y primero lo que empieza por lo que has escrito
    val results by produceState<Map<Kind, List<Item>>?>(null, query, index) {
        delay(250)
        val q = norm(query.trim())
        val idx = index
        value = if (q.length < 2 || idx == null) null
        else withContext(Dispatchers.Default) {
            idx.asSequence().filter { it.first.contains(q) }.groupBy { it.second.kind }
                .mapValues { (_, l) -> l.sortedBy { if (it.first.startsWith(q)) 0 else if (it.first.contains(" $q")) 1 else 2 }.map { it.second }.take(60) }
        }
    }

    // Actores y directores con ese nombre
    val people by produceState(emptyList<com.noirplus.tv.data.Tmdb.Person>(), query) {
        val q = query.trim()
        if (q.length < 3) { value = emptyList(); return@produceState }
        delay(450)
        value = runCatching { com.noirplus.tv.data.Tmdb.people(q) }.getOrDefault(emptyList())
    }

    fun keepQuery() {
        val q = query.trim()
        if (q.length >= 2) prefs.recentSearches = listOf(q) + prefs.recentSearches.filter { !it.equals(q, true) }
    }
    fun open(item: Item) {
        keepQuery()
        if (item.kind == Kind.LIVE) {
            val lives = results?.get(Kind.LIVE).orEmpty()
            nav.push(Screen.Player(PlayRequest(url = src.streamUrl(item), title = item.name, key = item.key, image = item.image,
                isLive = true, channels = lives, channelIndex = lives.indexOf(item).coerceAtLeast(0))))
        } else nav.push(Screen.Detail(item))
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK)
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it; keyboard?.hide() }
    }
    fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Qué quieres ver?")
        runCatching { voice.launch(i) }.onFailure {
            Toast.makeText(ctx, "Este aparato no tiene búsqueda por voz para otras apps", Toast.LENGTH_LONG).show()
        }
    }

    val peopleRow: @Composable () -> Unit = {
        Column {
            SectionTitle("Actores y directores")
            TvHorizontalScroll {
                LazyRow(contentPadding = PaddingValues(horizontal = edge, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(people, key = { it.id }) { p -> CategoryChip("${p.name}  ·  ${p.job}", selected = false) { keepQuery(); nav.push(Screen.Person(p.id, p.name)) } }
                }
            }
        }
    }
    // Con nombre y apellido (o si no hay ningún título) salen primero; si no, debajo de los títulos
    val peopleFirst = people.isNotEmpty() && (query.trim().contains(' ') || results?.isEmpty() == true)
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Row(Modifier.then(if (d.tv) Modifier.focusProperties { enter = { fieldFr } }.focusGroup() else Modifier).padding(horizontal = edge), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Busca películas, series o canales") },
                modifier = (if (d.compact) Modifier.weight(1f) else Modifier.width(520.dp)).focusRequester(fieldFr),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keepQuery()
                    keyboard?.hide()
                    focusManager.moveFocus(FocusDirection.Down)
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Col.Text,
                    unfocusedBorderColor = Col.Surface2,
                    focusedTextColor = Col.Text,
                    unfocusedTextColor = Col.Text,
                    cursorColor = Col.Accent,
                ),
            )
            ActionButton("Voz", key = "search-voice") { listen() }
            if (query.isNotEmpty() && !d.compact) ActionButton("Borrar", key = "search-clear") { query = "" }
        }
        val res = results
        when {
            !wantsSearch -> {
                val recent = remember(prefs.changes.intValue) { prefs.recentSearches }
                if (recent.isEmpty()) Message("Escribe al menos 2 letras o pulsa «Voz»")
                else Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                    Text("Búsquedas recientes", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = edge, bottom = 10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recent, key = { it }) { q -> CategoryChip(q, selected = false) { query = q } }
                        item(key = "\u0000clear") { CategoryChip("✕  Borrar recientes", selected = false) { prefs.recentSearches = emptyList() } }
                    }
                }
            }
            index == null || res == null -> Message("Buscando…")
            res.isEmpty() && people.isEmpty() -> Message("Sin resultados para «${query.trim()}»")
            // Tele y tableta: una fila por tipo. Móvil: cuadrícula con su título
            !d.compact -> TvRowScroll {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = d.bottomPad)) {
                    if (peopleFirst) item(key = "people") { peopleRow() }
                    GROUPS.forEach { (k, label) ->
                        val l = res[k].orEmpty()
                        if (l.isNotEmpty()) item(key = label) {
                            Column {
                                SectionTitle(label, year = if (l.size >= 60) "60+" else l.size.toString())
                                PosterRow("search-${k.name}", l, {}) { open(it) }
                            }
                        }
                    }
                    if (people.isNotEmpty() && !peopleFirst) item(key = "people") { peopleRow() }
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                if (people.isNotEmpty()) peopleRow()
                LazyVerticalGrid(
                columns = GridCells.Fixed(prefs.gridCols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = edge, end = edge, top = 16.dp, bottom = d.bottomPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GROUPS.forEach { (k, label) ->
                    val l = res[k].orEmpty()
                    if (l.isNotEmpty()) {
                        item(key = label, span = { GridItemSpan(maxLineSpan) }) { Text(label, color = Col.Text, fontSize = 16.sp) }
                        itemsIndexed(l, key = { i, r -> "$i:${r.key}" }) { _, item ->
                            PosterCard(item, memKey = "search/${item.key}", fill = true, onFocus = {}) { open(item) }
                        }
                    }
                }
                }
            }
        }
    }
}
