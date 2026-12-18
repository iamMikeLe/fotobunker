package app.fotobunker.admin

enum class NewUserProblem { USERNAME, PASSWORD }

// The rules of `POST /admin/users` in `openapi/api.yaml`; the server checks them again.
private val USERNAME_PATTERN = Regex("^[a-z0-9]([a-z0-9._-]{0,62}[a-z0-9_-])?$")
private const val MAX_USERNAME_LENGTH = 64
const val MIN_PASSWORD_LENGTH = 12
private const val MAX_PASSWORD_LENGTH = 1024

/** What is wrong with a new account's [username] and [password]; empty when the server would accept them. */
fun newUserProblems(
    username: String,
    password: String,
): Set<NewUserProblem> =
    buildSet {
        if (username.length > MAX_USERNAME_LENGTH || !USERNAME_PATTERN.matches(username)) add(NewUserProblem.USERNAME)
        if (password.length !in MIN_PASSWORD_LENGTH..MAX_PASSWORD_LENGTH) add(NewUserProblem.PASSWORD)
    }
