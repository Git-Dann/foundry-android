package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/** Narrows the list under it as you type. The search bar on the tabs is the one that finds everything. */
@Composable
fun FilterField(text: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    TextField(
        text, onChange, modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 8.dp),
        placeholder = { Text(hint, maxLines = 1) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (text.isEmpty()) null else { { IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Clear") } } },
        singleLine = true,
        shape = SearchBarDefaults.inputFieldShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = FoundryTheme.card, unfocusedContainerColor = FoundryTheme.card,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}
