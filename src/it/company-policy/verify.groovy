// Company policy from a jar, Several operations: what only the log shows.
def log = new File(basedir, "build.log").text
def count = { String text -> log.readLines().count { it.contains(text) } }
assert log =~ /Tests:\s+2/ && log =~ /Errors:\s+0/ && log =~ /Failures:\s*0/ : "the two MUnit tests did not both pass"
assert log =~ /Data policy loaded from \S+tenavu\/policy\.yaml/ : "no line names the policy loaded"
assert count("Data policy loaded from") == 1 : "the policy was not loaded exactly once"
assert count("The policy asks for hash and tenavu.policy.hash_key is not set") == 1 : "not exactly one warning about the key"
assert !log.contains("synthetic-loyalty") && !log.contains("synthetic-reference") : "a masked value is in the log"
return true
