package pl.llp.aircasting.data.auth

/** @param id the backend's; null when stored by a build that didn't keep it, until the profile is next fetched. */
data class AccountProfile(val name: String, val email: String, val id: Long? = null)