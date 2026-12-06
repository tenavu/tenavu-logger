// A debug session with a value and no expiry: the deployment fails and the message names the
// property, never the value.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu.debug.until is required') : "the build failed, but not because of tenavu.debug.until"
assert !log.contains('synthetic-key-8841') : "a configured value is in the output"
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
