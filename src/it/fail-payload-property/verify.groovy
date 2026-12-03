// Misspelt property: tenavu.payload.enabled=yes does not deploy.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu.payload.enabled must be true or false') : "the build failed, but not because of: " + 'tenavu.payload.enabled must be true or false'
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
