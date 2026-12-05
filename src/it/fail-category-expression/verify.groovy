// An expression in loggerCategory: the deployment fails, and each of the three elements is named.
def log = new File(basedir, "build.log").text
def refused = "An expression value was given for parameter 'loggerCategory' but it doesn't support expressions"
assert log.contains("java.lang.IllegalArgumentException: " + refused) : "the build failed, but not because of loggerCategory"
// The lines of log, log-to-target and log-request in app.xml.
[13, 14, 15].each { line -> assert log.contains("[app.xml:${line}]: " + refused) : "line ${line} was accepted" }
// The application did not deploy: no event was written.
assert !log.contains('"body":"synthetic message"')
return true
