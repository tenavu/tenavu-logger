// Invalid policy: an unknown key in tenavu/policy.yaml does not deploy.
def log = new File(basedir, "build.log").text
assert log.contains('tenavu-logger cannot load the data policy. Invalid ') : "the build failed, but not because of: " + 'tenavu-logger cannot load the data policy. Invalid '
assert log.contains('tenavu/policy.yaml') : "the build failed, but not because of: " + 'tenavu/policy.yaml'
assert log.contains("unknown key 'mood'") : "the build failed, but not because of: " + "unknown key 'mood'"
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
