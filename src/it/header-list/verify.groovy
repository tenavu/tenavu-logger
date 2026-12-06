// An own header list and a plain hash key, as an application sets them: both tests passed (exactly two).
def log = new File(basedir, "build.log").text
assert log =~ /Tests:\s+2(?!\d)/ && log =~ /Errors:\s+0(?!\d)/ && log =~ /Failures:\s*0(?!\d)/ : "the MUnit tests did not pass"
assert !log.contains("tenavu.policy.hash_key is not set") : "the key was not found"
assert !log.contains("synthetic-loyalty") && !log.contains("synthetic-hash-key") : "a value is in the log"
return true
