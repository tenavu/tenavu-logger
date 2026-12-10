## Decision

Read the variable in `AutomaticFlows.derivedEnd`, where `httpStatus` is read; no new type or
property. It wins only when an error left the flow, because there it is what the listener's
documented `http:error-response` sends, while `httpStatus` may still hold the success status the
flow set before failing (a `201` set before a call that fails).

A value an earlier handler left, swallowed by an `on-error-continue` before another error leaves the
flow, also wins. It is what the documented listener block answers; an application whose listener
reads something else can see the wrong status (accepted limit, proposal).
