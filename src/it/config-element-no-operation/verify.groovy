// The element and no operation of the extension: the one test passed.
def log = new File(basedir, "build.log").text
assert !log.contains("BUILD FAILURE") : "the application's build failed (see its build.log)"
def runs = (log =~ /test result: Tests:\s+(\d+)/).collect { it[1] as int }
assert runs == [1] : "unexpected number of tests: ${runs}"
assert !(log =~ /(Errors|Failures):\s*[1-9]/) : "the MUnit test did not pass"
return true
