// No environment: without tenavu.environment.name the application does not deploy.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu-logger needs the property tenavu.environment.name, which is absent or empty') : "the build failed, but not because of: " + 'tenavu-logger needs the property tenavu.environment.name, which is absent or empty'
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
