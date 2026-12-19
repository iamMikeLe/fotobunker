package app.fotobunker.signin

import app.fotobunker.session.Session
import app.fotobunker.session.SessionRepository
import app.fotobunker.session.SignInResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignInViewModelTest {
    private class FakeRepository(
        var result: SignInResult,
    ) : SessionRepository {
        val attempts = mutableListOf<Triple<String, String, String>>()
        override val session: Flow<Session?> = emptyFlow()

        override suspend fun signIn(
            serverAddress: String,
            username: String,
            password: String,
        ): SignInResult {
            attempts += Triple(serverAddress, username, password)
            return result
        }

        override suspend fun signOut() = Unit
    }

    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    private fun filled(repository: FakeRepository) =
        SignInViewModel(repository).also {
            it.onServerAddressChange("example.com")
            it.onUsernameChange("mike")
            it.onPasswordChange("secret")
        }

    @Test
    fun `sign in needs all three fields`() {
        val viewModel = SignInViewModel(FakeRepository(SignInResult.Success))
        assertFalse(viewModel.state.value.canSubmit)

        viewModel.onServerAddressChange("example.com")
        viewModel.onUsernameChange("mike")
        assertFalse(viewModel.state.value.canSubmit)

        viewModel.onPasswordChange("secret")
        assertTrue(viewModel.state.value.canSubmit)
    }

    @Test
    fun `a successful sign in sends the fields and shows no error`() =
        runTest {
            val repository = FakeRepository(SignInResult.Success)
            val viewModel = filled(repository)

            viewModel.submit()

            assertEquals(listOf(Triple("example.com", "mike", "secret")), repository.attempts)
            assertNull(viewModel.state.value.failure)
            assertFalse(viewModel.state.value.isSigningIn)
        }

    @Test
    fun `a successful sign in clears the password and keeps the server and username`() =
        runTest {
            val viewModel = filled(FakeRepository(SignInResult.Success))

            viewModel.submit()

            assertEquals("", viewModel.state.value.password)
            assertEquals("example.com", viewModel.state.value.serverAddress)
            assertEquals("mike", viewModel.state.value.username)
        }

    @Test
    fun `a failed sign in keeps the password`() =
        runTest {
            val viewModel = filled(FakeRepository(SignInResult.WrongCredentials))

            viewModel.submit()

            assertEquals("secret", viewModel.state.value.password)
        }

    @Test
    fun `a failure is shown and cleared when the person edits a field`() =
        runTest {
            val viewModel = filled(FakeRepository(SignInResult.WrongCredentials))

            viewModel.submit()
            assertEquals(SignInResult.WrongCredentials, viewModel.state.value.failure)
            assertFalse(viewModel.state.value.isSigningIn)

            viewModel.onPasswordChange("other")
            assertNull(viewModel.state.value.failure)
        }

    @Test
    fun `submit does nothing while a field is empty`() =
        runTest {
            val repository = FakeRepository(SignInResult.Success)
            val viewModel = SignInViewModel(repository)

            viewModel.submit()

            assertTrue(repository.attempts.isEmpty())
        }
}
