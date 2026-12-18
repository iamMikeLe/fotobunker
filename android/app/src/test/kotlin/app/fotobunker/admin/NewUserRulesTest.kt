package app.fotobunker.admin

import org.junit.Assert.assertEquals
import org.junit.Test

class NewUserRulesTest {
    @Test
    fun `a lowercase name and a twelve character password are accepted`() {
        assertEquals(emptySet<NewUserProblem>(), newUserProblems("sam.lee-1", "twelve-chars"))
    }

    @Test
    fun `names and passwords the server would refuse are reported`() {
        assertEquals(setOf(NewUserProblem.USERNAME, NewUserProblem.PASSWORD), newUserProblems("Sam Lee", "short"))
        assertEquals(setOf(NewUserProblem.USERNAME), newUserProblems("", "twelve-chars"))
        assertEquals(setOf(NewUserProblem.USERNAME), newUserProblems("sam.", "twelve-chars"))
        assertEquals(setOf(NewUserProblem.USERNAME), newUserProblems("a".repeat(65), "twelve-chars"))
    }

    @Test
    fun `a quota in gigabytes becomes bytes, an empty one means no limit`() {
        assertEquals(QuotaInput.Unlimited, parseQuotaGigabytes(" "))
        assertEquals(QuotaInput.Limited(2_500_000_000L), parseQuotaGigabytes("2,5"))
        assertEquals(QuotaInput.Invalid, parseQuotaGigabytes("lots"))
        assertEquals(QuotaInput.Invalid, parseQuotaGigabytes("-1"))
    }
}
