// The end of the session: 12 hours from now, in the form the contract names. The contract allows
// 24 hours at most, so the application cannot hold a fixed date; it reads this file.
import java.time.Instant
import java.time.temporal.ChronoUnit

def until = Instant.now().plus(12, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS)
new File(basedir, "src/main/resources/debug-until.properties").text = "tenavu.debug.until=${until}\n"
return true
