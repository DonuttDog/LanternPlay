package app.remoteplayer.ui.novel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.remoteplayer.i18n.*
import app.remoteplayer.novel.SearchHit
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take

private const val MAX_HITS = 500

@Composable
fun SearchContent(initial: String, search: (String) -> Flow<SearchHit>, onQuery: (String) -> Unit, onOpen: (SearchHit) -> Unit) {
    var query by rememberSaveable { mutableStateOf(initial) }
    val hits = remember { mutableStateListOf<SearchHit>() }
    var running by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (initial.isEmpty()) focus.requestFocus() }
    LaunchedEffect(query) {
        onQuery(query)
        hits.clear()
        running = query.isNotBlank()
        if (query.isBlank()) return@LaunchedEffect
        delay(300)
        search(query.trim()).take(MAX_HITS).collect { hits += it }
        running = false
    }
    Column(Modifier.imePadding()) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.lg).focusRequester(focus),
            placeholder = { Text(tr(MR.strings.search_this_book)) }, singleLine = true, shape = MaterialTheme.shapes.large,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, tr(MR.strings.clear_2)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        if (query.isNotBlank()) Text(
            when {
                running -> tr(MR.strings.found_still_searching, hits.size)
                hits.isEmpty() -> tr(MR.strings.nothing_found_2)
                hits.size >= MAX_HITS -> tr(MR.strings.only_the_first_are_listed, MAX_HITS)
                else -> tr(MR.strings.found_2, hits.size)
            },
            Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val accent = MaterialTheme.colorScheme.primary
        LazyColumn(Modifier.weight(1f)) {
            items(hits) { h ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(h) }.padding(horizontal = 20.dp, vertical = Dimens.md)) {
                    if (h.chapter.isNotEmpty()) Text(h.chapter, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildAnnotatedString {
                            append(h.before)
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(h.match) }
                            append(h.after)
                        },
                        style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
