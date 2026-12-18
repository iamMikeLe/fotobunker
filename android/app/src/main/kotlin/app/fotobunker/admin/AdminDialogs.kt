package app.fotobunker.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.fotobunker.R

/** What the person typed as a quota in gigabytes. */
sealed interface QuotaInput {
    data object Unlimited : QuotaInput

    data class Limited(
        val bytes: Long,
    ) : QuotaInput

    data object Invalid : QuotaInput
}

internal const val BYTES_PER_GIGABYTE = 1_000_000_000L

/** [bytes] as the gigabytes a person would type: 2.5 for 2.5 GB, 2 for 2 GB, never a trailing zero. */
fun quotaGigabytesText(bytes: Long): String =
    java.math
        .BigDecimal(bytes)
        .divide(java.math.BigDecimal(BYTES_PER_GIGABYTE))
        .stripTrailingZeros()
        .toPlainString()

/** An empty field means no limit; a number is gigabytes, the same unit the storage figures are shown in. */
fun parseQuotaGigabytes(text: String): QuotaInput {
    if (text.isBlank()) return QuotaInput.Unlimited
    val gigabytes = text.trim().replace(',', '.').toDoubleOrNull()
    if (gigabytes == null ||
        gigabytes.isNaN() ||
        gigabytes < 0 ||
        gigabytes > Long.MAX_VALUE / BYTES_PER_GIGABYTE
    ) {
        return QuotaInput.Invalid
    }
    return QuotaInput.Limited((gigabytes * BYTES_PER_GIGABYTE).toLong())
}

@Composable
private fun DialogFrame(
    title: String,
    confirm: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    error: String?,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
fun AddUserDialog(
    error: String?,
    onAdd: (username: String, password: String, quotaBytes: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var quota by rememberSaveable { mutableStateOf("") }
    val problems = newUserProblems(username, password)
    val quotaInput = parseQuotaGigabytes(quota)
    DialogFrame(
        title = stringResource(R.string.admin_add_user),
        confirm = stringResource(R.string.admin_add),
        confirmEnabled = problems.isEmpty() && quotaInput != QuotaInput.Invalid,
        onConfirm = { onAdd(username, password, (quotaInput as? QuotaInput.Limited)?.bytes) },
        onDismiss = onDismiss,
        error = error,
    ) {
        OutlinedTextField(
            username,
            { username = it },
            label = { Text(stringResource(R.string.admin_username)) },
            supportingText = { Text(stringResource(R.string.admin_username_rules)) },
            isError = username.isNotEmpty() && NewUserProblem.USERNAME in problems,
            singleLine = true,
        )
        PasswordField(password) { password = it }
        QuotaField(quota, quotaInput) { quota = it }
    }
}

@Composable
fun PasswordDialog(
    username: String,
    error: String?,
    onReset: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by rememberSaveable { mutableStateOf("") }
    DialogFrame(
        title = stringResource(R.string.admin_reset_password_for, username),
        confirm = stringResource(R.string.admin_reset),
        confirmEnabled = NewUserProblem.PASSWORD !in newUserProblems("a", password),
        onConfirm = { onReset(password) },
        onDismiss = onDismiss,
        error = error,
    ) {
        PasswordField(password) { password = it }
        Text(stringResource(R.string.admin_reset_password_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun QuotaDialog(
    username: String,
    currentGigabytes: String,
    error: String?,
    onSave: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var quota by rememberSaveable { mutableStateOf(currentGigabytes) }
    val input = parseQuotaGigabytes(quota)
    DialogFrame(
        title = stringResource(R.string.admin_quota_for, username),
        confirm = stringResource(R.string.admin_save),
        confirmEnabled = input != QuotaInput.Invalid,
        onConfirm = { onSave((input as? QuotaInput.Limited)?.bytes) },
        onDismiss = onDismiss,
        error = error,
    ) {
        QuotaField(quota, input) { quota = it }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(stringResource(R.string.admin_password)) },
        supportingText = { Text(stringResource(R.string.admin_password_rules, MIN_PASSWORD_LENGTH)) },
        isError = value.isNotEmpty() && NewUserProblem.PASSWORD in newUserProblems("a", value),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}

@Composable
private fun QuotaField(
    value: String,
    input: QuotaInput,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(stringResource(R.string.admin_quota_gigabytes)) },
        supportingText = { Text(stringResource(R.string.admin_quota_empty_means_no_limit)) },
        isError = input == QuotaInput.Invalid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
