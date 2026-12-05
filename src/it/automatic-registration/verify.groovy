// Automatic registration: each execution ran its own tests, and they passed.
def log = new File(basedir, "build.log").text
def runs = (log =~ /test result: Tests:\s+(\d+)/).collect { it[1] as int }
assert runs == [1, 2] : "expected one test with nothing set and two with both switches, got ${runs}"
assert !(log =~ /(Errors|Failures):\s*[1-9]/) : "an MUnit test did not pass"
return true
