// Plain hash key: the test passed, and the key was found (no fall back to redacting).
def log = new File(basedir, "build.log").text
assert log =~ /Tests:\s+1/ && log =~ /Errors:\s+0/ && log =~ /Failures:\s*0/ : "the MUnit test did not pass"
assert !log.contains("tenavu.policy.hash_key is not set") : "the key was not found"
assert !log.contains("synthetic-loyalty") && !log.contains("synthetic-hash-key") : "a value is in the log"
return true
