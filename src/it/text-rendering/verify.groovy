// The text rendering as an application sets it: the suite passed, and no secret is in the log.
def log = new File(basedir, "build.log").text
assert log =~ /Tests:\s+5/ && log =~ /Errors:\s+0/ && log =~ /Failures:\s*0/ : "the MUnit tests did not pass"
assert !log.contains("4111111111111111") : "a card number is in the log"
return true
