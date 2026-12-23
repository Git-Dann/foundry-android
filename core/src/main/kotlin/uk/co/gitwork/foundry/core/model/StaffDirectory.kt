package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get

/** Everyone on the team: `GET /api/staff` (needs the Staff permission). */
@Serializable
data class StaffDirectory(val people: List<Person>) {
    @Serializable
    data class Person(
        val key: String,
        /** Their Staff record, which is what a link to someone names. */
        val recordId: String? = null,
        val name: String,
        val preferredName: String? = null,
        val pronouns: String? = null,
        val email: String? = null,
        val avatarUrl: String? = null,
        val jobTitle: String? = null,
        val department: String? = null,
        /** EMPLOYEE, CONTRACTOR and so on; null when nobody has said. */
        val employmentType: String? = null,
        /** "2024-03-04", read as midnight UTC. */
        val startDate: Timestamp? = null,
        val managerName: String? = null,
        val primaryStack: String? = null,
        val currentClients: List<ClientRef>,
    ) {
        @Serializable data class ClientRef(val name: String, val slug: String? = null)

        val employmentLabel: String? get() = employmentType?.let(::inWords)

        fun matches(query: String): Boolean {
            val words = query.trim()
            return words.isEmpty() || (listOfNotNull(name, preferredName, email, jobTitle, department, primaryStack) + currentClients.map { it.name })
                .any { TextRules.contains(it, words) }
        }
    }
}

object StaffDirectoryApi {
    fun staff(): Endpoint<StaffDirectory> = get("api/staff")
}
