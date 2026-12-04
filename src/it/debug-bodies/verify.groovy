// The scope's bodies at DEBUG: the suite passed.
def log = new File(basedir, "build.log").text
assert log =~ /Tests:\s+2/ && log =~ /Errors:\s+0/ && log =~ /Failures:\s*0/ : "the MUnit tests did not pass"
return true
