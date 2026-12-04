// Wrong value: tenavu.log.format=TEXT does not deploy, and the failure names the property.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu.log.format must be json or text') : "the build failed, but not because of: " + 'tenavu.log.format must be json or text'
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"') && !log.contains('INFO - synthetic message')
return true
