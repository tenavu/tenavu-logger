// Wrong layer: the deployment fails and the message names the property.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu.api.layer must be experience, process or system') : "the build failed, but not because of tenavu.api.layer"
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
