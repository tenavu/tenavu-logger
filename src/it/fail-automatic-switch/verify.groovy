// Wrong value: the deployment fails, naming the property.
def log = new File(basedir, "build.log").text
def expected = 'tenavu-logger: tenavu.trace.flows.enabled must be true or false'
assert log.contains(expected) : "the build failed, but not because of: " + expected
return true
