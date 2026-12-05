// Automatic flow events: each set of properties ran its own suite, and every test passed.
def log = new File(basedir, "build.log").text
assert !log.contains("BUILD FAILURE") : "the application's build failed (see its build.log): " +
    log.readLines().find { it.startsWith("[ERROR]") }
def runs = (log =~ /test result: Tests:\s+(\d+)/).collect { it[1] as int }
assert runs == [16, 2, 1, 1] : "unexpected number of tests: ${runs}"
assert !(log =~ /(Errors|Failures):\s*[1-9]/) : "an MUnit test did not pass"
return true
