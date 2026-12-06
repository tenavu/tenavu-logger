// Automatic call events: each set of properties ran its own suite, and every test passed.
def log = new File(basedir, "build.log").text
// A failed build says which test and why: CI keeps no build.log of the application.
assert !log.contains("BUILD FAILURE") : "the application's build failed (see its build.log): " +
    log.readLines().findAll { it =~ /FAIL|[Ff]ailed|Expected|expected|but was|Exception/ }.take(25)
        .collect { it.take(400) }.join("\n")
def runs = (log =~ /test result: Tests:\s+(\d+)/).collect { it[1] as int }
assert runs == [17, 1, 8] : "unexpected number of tests: ${runs}"
assert !(log =~ /(Errors|Failures):\s*[1-9]/) : "an MUnit test did not pass"
return true
