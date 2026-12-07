// The global element: the three suites that write events passed (one test each), and the fourth, whose
// values differ, passed too: 3 invocations, 1 test each.
def log = new File(basedir, "build.log").text
assert !log.contains("BUILD FAILURE") : "the application's build failed (see its build.log): " +
    log.readLines().findAll { it =~ /FAILURE - test|^Expected|AssertionError:|^\[ERROR\]/ }.take(15).collect { it.take(300) }.join("\n")
def runs = (log =~ /test result: Tests:\s+(\d+)/).collect { it[1] as int }
assert runs == [1, 1, 1] : "unexpected number of tests: ${runs}"
assert !(log =~ /(Errors|Failures):\s*[1-9]/) : "an MUnit test did not pass"
return true
