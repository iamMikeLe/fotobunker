package app.fotobunker.signin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.R
import app.fotobunker.session.SignInResult
import app.fotobunker.theme.FotobunkerTheme

@Composable
fun SignInRoute(viewModel: SignInViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    SignInScreen(
        state = state,
        onServerAddressChange = viewModel::onServerAddressChange,
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onSubmit = viewModel::submit,
    )
}

@Composable
fun SignInScreen(
    state: SignInUiState,
    onServerAddressChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 96.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Header()
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val addressFailure = (state.failure as? SignInResult.InvalidAddress)?.error
            FormField(
                label = stringResource(R.string.sign_in_server),
                value = state.serverAddress,
                onValueChange = onServerAddressChange,
                keyboardType = KeyboardType.Uri,
                error = addressFailure?.let { addressErrorText(it) },
            )
            FormField(
                label = stringResource(R.string.sign_in_username),
                value = state.username,
                onValueChange = onUsernameChange,
                keyboardType = KeyboardType.Text,
            )
            FormField(
                label = stringResource(R.string.sign_in_password),
                value = state.password,
                onValueChange = onPasswordChange,
                keyboardType = KeyboardType.Password,
                isPassword = true,
                imeAction = ImeAction.Go,
                onGo = onSubmit,
            )
            val message = state.failure?.takeUnless { it is SignInResult.InvalidAddress }?.let { failureText(it) }
            if (message != null) {
                Text(text = message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = onSubmit,
                enabled = state.canSubmit,
                shape = FotobunkerTheme.cardShape,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (state.isSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(R.string.sign_in_button), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        NoSignUpNote()
    }
}

@Composable
private fun Header() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            modifier = Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            stringResource(R.string.sign_in_tagline),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
    error: String? = null,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onGo: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        shape = FotobunkerTheme.controlShape,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun NoSignUpNote() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(FotobunkerTheme.colors.chip, FotobunkerTheme.cardShape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(R.string.sign_in_no_sign_up),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun addressErrorText(error: ServerAddressError) =
    stringResource(
        when (error) {
            ServerAddressError.EMPTY -> R.string.sign_in_error_address_empty
            ServerAddressError.MALFORMED -> R.string.sign_in_error_address_malformed
            ServerAddressError.INSECURE_HTTP -> R.string.sign_in_error_address_http
        },
    )

@Composable
private fun failureText(failure: SignInResult.Failure): String =
    when (failure) {
        is SignInResult.InvalidAddress -> addressErrorText(failure.error)
        SignInResult.WrongCredentials -> stringResource(R.string.sign_in_error_wrong_password)
        is SignInResult.RateLimited ->
            failure.retryAfterSeconds?.let { pluralStringResource(R.plurals.sign_in_error_rate_limited_seconds, it, it) }
                ?: stringResource(R.string.sign_in_error_rate_limited)
        SignInResult.Unreachable -> stringResource(R.string.sign_in_error_unreachable)
        SignInResult.StorageError -> stringResource(R.string.sign_in_error_storage)
        SignInResult.ServerError -> stringResource(R.string.sign_in_error_server)
    }
