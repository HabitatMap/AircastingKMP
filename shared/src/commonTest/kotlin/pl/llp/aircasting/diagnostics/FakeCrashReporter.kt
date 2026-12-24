package pl.llp.aircasting.diagnostics

class FakeCrashReporter : CrashReporter {
  val breadcrumbs = mutableListOf<String>()
  val recorded = mutableListOf<Throwable>()
  val keys = mutableMapOf<String, String>()

  override fun log(message: String) {
    breadcrumbs += message
  }

  override fun record(failure: Throwable) {
    recorded += failure
  }

  override fun setKey(key: String, value: String) {
    keys[key] = value
  }
  var account: Long? = null
    private set // or its setter clashes with setAccount on the JVM

  override fun setAccount(id: Long?) {
    account = id
  }
}
