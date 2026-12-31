package com.noirplus.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Item
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.Library
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Tmdb
import kotlinx.coroutines.delay

/** Lo que tienes en tu lista de un actor, una actriz, un director o una directora. [id]: el de TMDB, si ya se sabe. */
@Composable
fun PersonScreen(id: String?, name: String) {
    val nav = LocalNav.current
    val d = LocalDims.current
    val mem = LocalFocusMemory.current
    val firstFr = remember { FocusRequester() }
    val found by produceState<List<Pair<Kind, List<Item>>>?>(null, id, name, Repo.dataVersion.intValue) {
        val pid = id ?: runCatching { Tmdb.people(name) }.getOrDefault(emptyList()).firstOrNull()?.id
        value = if (pid == null) emptyList() else listOf(Kind.MOVIE, Kind.SERIES).map { k ->
            k to try { Library.items(k, Library.PERSON + pid) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { emptyList() }
        }.filter { it.second.isNotEmpty() }
    }
    LaunchedEffect(found) {
        if (!d.tv || found.isNullOrEmpty() || mem.restore) return@LaunchedEffect
        delay(150)
        runCatching { firstFr.requestFocus() }
    }
    val total = found?.sumOf { it.second.size } ?: 0
    fun label(k: Kind) = if (k == Kind.MOVIE) "Películas" else "Series"
    Column(Modifier.fillMaxSize().padding(top = if (d.tv) 30.dp else 18.dp)) {
        Text(name, color = Col.Text, fontSize = if (d.compact) 24.sp else 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = d.edge))
        if (total > 0) Text(if (total == 1) "1 título en tu lista" else "$total títulos en tu lista", color = Col.Sub, fontSize = 14.sp,
            modifier = Modifier.padding(start = d.edge, top = 4.dp, bottom = 6.dp))
        val f = found
        when {
            f == null -> Message("Buscando…")
            f.isEmpty() -> Message("No hay nada de $name en tu lista")
            !d.compact -> TvRowScroll {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = d.bottomPad)) {
                    f.forEachIndexed { i, (k, l) ->
                        item(key = k.name) {
                            Column {
                                SectionTitle(label(k), year = l.size.toString())
                                PosterRow("person-${k.name}", l, {}, firstFocus = if (i == 0) firstFr else null) { nav.push(Screen.Detail(it)) }
                            }
                        }
                    }
                }
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(Repo.prefs.gridCols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = d.edge, end = d.edge, top = 12.dp, bottom = d.bottomPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                f.forEach { (k, l) ->
                    item(key = k.name, span = { GridItemSpan(maxLineSpan) }) { Text(label(k), color = Col.Text, fontSize = 16.sp) }
                    itemsIndexed(l, key = { i, it -> "$i:${it.key}" }) { _, it ->
                        PosterCard(it, memKey = "person/${it.key}", fill = true, onFocus = {}) { nav.push(Screen.Detail(it)) }
                    }
                }
            }
        }
    }
}
