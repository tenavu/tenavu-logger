## MODIFIED Requirements

### Requirement: Response fields
`client.start` SHALL add `tenavu.media_type` and, for `http`, `http.request.body.size` of `payload`, unread. When the operation sends something that is not `#[payload]` and the scope's XML names no `payload`, it SHALL add neither, nor `tenavu.payload`. A successful `http` `client.end` SHALL add `http.response.body.size` (the result's length, or its `Content-Length`) only when the attributes are the call's own.

#### Scenario: HTTP answer
- **WHEN** the scope wraps a GET that answers `200` with a 14-byte JSON body and `Content-Length: 14`
- **THEN** `client.end` holds `http.response.body.size` `14`, and `http.response.status_code` `200` (requirement "Fields per connector")

#### Scenario: Write after a call
- **WHEN** a scope wraps `file:write` after an HTTP call in the same flow
- **THEN** its `client.end` has no `http.*` field

#### Scenario: The call builds its body
- **WHEN** the scope wraps an `http:request` with its own `http:body` and names no `payload`
- **THEN** `client.start` has no `http.request.body.size` and no `tenavu.media_type`

#### Scenario: The scope names the payload
- **WHEN** the scope sets `payload` to what the call sends
- **THEN** `client.start` has the size and media type of it
