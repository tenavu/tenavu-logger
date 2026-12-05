// An own header list as an application sets it: the suite passed.
def log = new File(basedir, "build.log").text
assert log =~ /Tests:\s+1/ && log =~ /Errors:\s+0/ && log =~ /Failures:\s*0/ : "the MUnit tests did not pass"
return true
