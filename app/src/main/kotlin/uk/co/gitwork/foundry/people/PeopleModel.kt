package uk.co.gitwork.foundry.people

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.StaffDirectory
import uk.co.gitwork.foundry.core.model.StaffDirectoryApi
import uk.co.gitwork.foundry.core.model.TextRules
import uk.co.gitwork.foundry.ui.Loadable
import java.text.Normalizer

enum class PeopleGrouping(val title: String) { NAME("Name"), DEPARTMENT("Department"), CLIENT("Client") }

/** Everyone on the team. */
class PeopleModel(private val api: ApiClient) : ViewModel() {
    var state by mutableStateOf<Loadable<StaffDirectory>>(Loadable.Loading)
        private set
    var search by mutableStateOf("")
    var grouping by mutableStateOf(PeopleGrouping.NAME)

    suspend fun refresh(): ApiError? {
        val request = StaffDirectoryApi.staff()
        if (state.valueOrNull == null) api.cached(request)?.let { state = Loadable.Ready(it) }
        try {
            state = Loadable.Ready(api.send(request))
            return null
        } catch (error: ApiError) {
            if (state.valueOrNull == null) state = Loadable.Failed(error)
            return error
        }
    }

    fun person(id: String): StaffDirectory.Person? = state.valueOrNull?.people?.firstOrNull { it.pageId == id }
}

/** What a link to someone names: their Staff record, or their key when they have none. */
val StaffDirectory.Person.pageId: String get() = recordId ?: key

/** Under a letter, a department or a client. Someone on two clients is under both; someone with none is last. */
internal fun peopleGroups(people: List<StaffDirectory.Person>, grouping: PeopleGrouping, search: String): List<Pair<String, List<StaffDirectory.Person>>> {
    val none = if (grouping == PeopleGrouping.CLIENT) "Not on a client" else "No department"
    val groups = mutableMapOf<String, MutableList<StaffDirectory.Person>>()
    people.filter { it.matches(search) }.sortedWith(compareBy(TextRules.byName) { it.name }).forEach { person ->
        val titles = when (grouping) {
            PeopleGrouping.NAME -> listOf(Normalizer.normalize(person.name.take(1), Normalizer.Form.NFD).take(1).uppercase().ifEmpty { "#" })
            PeopleGrouping.DEPARTMENT -> listOf(person.department?.takeIf { it.isNotBlank() } ?: none)
            PeopleGrouping.CLIENT -> person.currentClients.map { it.name }.distinct().ifEmpty { listOf(none) }
        }
        titles.forEach { groups.getOrPut(it) { mutableListOf() } += person }
    }
    return groups.toList().sortedWith(compareBy<Pair<String, *>> { it.first == none }.thenBy(TextRules.byName) { it.first })
}
