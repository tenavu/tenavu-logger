# Changelog

## 1.0.0 (2026-12-16)


### ⚠ BREAKING CHANGES

* json only, no MDC, and the process stage normalised ([#12](https://github.com/tenavu/tenavu-logger/issues/12))
* trace points by kind, automatic context per point and two renderings ([#11](https://github.com/tenavu/tenavu-logger/issues/11))

### Features

* API layer, business key and outcome category ([#17](https://github.com/tenavu/tenavu-logger/issues/17)) ([7a16297](https://github.com/tenavu/tenavu-logger/commit/7a162972a4bc533b4db33400b04eb94d6be47ca1))
* automatic flow and call events, off by default ([#19](https://github.com/tenavu/tenavu-logger/issues/19)) ([7406264](https://github.com/tenavu/tenavu-logger/commit/7406264a8b5924cbddc826b6249c7f2b5a6d9457))
* debug one request for a limited time ([#21](https://github.com/tenavu/tenavu-logger/issues/21)) ([fb867fe](https://github.com/tenavu/tenavu-logger/commit/fb867fe33f6dd4bf260d27da544122c51600d497))
* execution summary on the end of a flow ([#20](https://github.com/tenavu/tenavu-logger/issues/20)) ([ecd75c5](https://github.com/tenavu/tenavu-logger/commit/ecd75c584f534a6200c7a2899579e2d73c851f74))
* follow the masking floor of the contract ([#22](https://github.com/tenavu/tenavu-logger/issues/22)) ([b5d60af](https://github.com/tenavu/tenavu-logger/commit/b5d60aff4e93fba0b1c00dd5d6ebedd240e3f265))
* json only, no MDC, and the process stage normalised ([#12](https://github.com/tenavu/tenavu-logger/issues/12)) ([9ea65e9](https://github.com/tenavu/tenavu-logger/commit/9ea65e985b1430deff6e222aa3239ee7b29f2319))
* lists, examples and the global element in the editor, log-json, README for the developer ([#35](https://github.com/tenavu/tenavu-logger/issues/35)) ([8a8d57b](https://github.com/tenavu/tenavu-logger/commit/8a8d57b55d071b67538cffc3275085aa03e13652))
* log categories under tenavu.logger ([#18](https://github.com/tenavu/tenavu-logger/issues/18)) ([089f8f3](https://github.com/tenavu/tenavu-logger/commit/089f8f3ddcc4068446e6aaac5e9ed5a03ad5c20f))
* log-request fills the fields per connector ([#14](https://github.com/tenavu/tenavu-logger/issues/14)) ([f893d37](https://github.com/tenavu/tenavu-logger/commit/f893d37433aec3bd939b4ee19d4877429e15092c))
* take referenceId and upstreamCode in the causes of a problem (SW-380) ([#42](https://github.com/tenavu/tenavu-logger/issues/42)) ([3740230](https://github.com/tenavu/tenavu-logger/commit/374023048d6cdfdc981e97c476cd1f9209892d82))
* take the problem of tenavu-errors and log the real error ([#39](https://github.com/tenavu/tenavu-logger/issues/39)) ([5dc707f](https://github.com/tenavu/tenavu-logger/commit/5dc707f2a867416aaff9541ab6c1deefe8a41742))
* tenavu-logger, structured logging for Mule 4 ([beb0802](https://github.com/tenavu/tenavu-logger/commit/beb0802af772c2e72227d3d926a7cffc8084c44c))
* the icon with the current mark of tenavu ([#57](https://github.com/tenavu/tenavu-logger/issues/57)) ([d71e79f](https://github.com/tenavu/tenavu-logger/commit/d71e79f3f17e349fd74ecdcfabe7d2707ad84dcc))
* trace points by kind, automatic context per point and two renderings ([#11](https://github.com/tenavu/tenavu-logger/issues/11)) ([673314f](https://github.com/tenavu/tenavu-logger/commit/673314f95b5ce8a3e35704c0de0dca5c5466ccb7))
* trace_id and span_id, text/json as JSON, and the open items before 1.0.0 ([#41](https://github.com/tenavu/tenavu-logger/issues/41)) ([146343b](https://github.com/tenavu/tenavu-logger/commit/146343bb8748d0a24528aba20f2cc2efd43b0bfe))


### Bug Fixes

* a connection failure inside log-request keeps the connector type ([#13](https://github.com/tenavu/tenavu-logger/issues/13)) ([0fe6b17](https://github.com/tenavu/tenavu-logger/commit/0fe6b1786ffff181db778b78c644411272a71e42))
* keep a database error out of the error event under another type ([3787e57](https://github.com/tenavu/tenavu-logger/commit/3787e5720f57aa336c916c79bcd8ada5c594d218))
* keep a database error out of the error event under another type ([c22470c](https://github.com/tenavu/tenavu-logger/commit/c22470c485fcd6c220248203882c5b9a05ff2f42))
* keep the error response of an intercepted call that fails (SW-386) ([#43](https://github.com/tenavu/tenavu-logger/issues/43)) ([1fada7a](https://github.com/tenavu/tenavu-logger/commit/1fada7ac4704d7f9e643609cd9174bd6c7962e1b))
* status of a failed flow handled by tenavu-errors (SW-387) ([#44](https://github.com/tenavu/tenavu-logger/issues/44)) ([1b656cc](https://github.com/tenavu/tenavu-logger/commit/1b656cc3b7b5a7fb4abd20a33fa52afb4c55807d))
* the publish steps read the settings with the Central token ([#36](https://github.com/tenavu/tenavu-logger/issues/36)) ([353d424](https://github.com/tenavu/tenavu-logger/commit/353d42487da199a0af75d5109574b54d45bb4e74))
* wait for the notified status of a targeted http:request ([#27](https://github.com/tenavu/tenavu-logger/issues/27)) ([47c2174](https://github.com/tenavu/tenavu-logger/commit/47c21749419b1c2223938b92337afbcf39242634))
* warn when the suppressed errors cannot be read, and state the limits ([2231d37](https://github.com/tenavu/tenavu-logger/commit/2231d3788c67fea3ef77d6669b0e098d7081331c))


### Performance Improvements

* prepare the first event at the deployment, not in the first request ([#56](https://github.com/tenavu/tenavu-logger/issues/56)) ([af12b81](https://github.com/tenavu/tenavu-logger/commit/af12b814adb4477793c822f2f1478277b12e6491))


### Documentation

* a short README that points to tenavu.com ([#54](https://github.com/tenavu/tenavu-logger/issues/54)) ([e6aac93](https://github.com/tenavu/tenavu-logger/commit/e6aac93f84a44f8775e5acc5161117ff1c011529))
* archive the public surface change and record the publishing setup ([#37](https://github.com/tenavu/tenavu-logger/issues/37)) ([2d5a3b6](https://github.com/tenavu/tenavu-logger/commit/2d5a3b6736ea0acb0687a678cc1a018b16586bd5))
* follow the new layout of the example application (SW-328) ([#52](https://github.com/tenavu/tenavu-logger/issues/52)) ([52a5937](https://github.com/tenavu/tenavu-logger/commit/52a593738fe7e2eb3c204abf32f939517aa7070b))
* log events on CloudHub 2.0 and the scope verified there ([#10](https://github.com/tenavu/tenavu-logger/issues/10)) ([007fca1](https://github.com/tenavu/tenavu-logger/commit/007fca122b7724951f456d48465adc40cfe98cb0))
* the environment command sends a boolean ([#45](https://github.com/tenavu/tenavu-logger/issues/45)) ([2951f7c](https://github.com/tenavu/tenavu-logger/commit/2951f7c78ab83941a441f29aac0e781b4a5844f5))
* the missing steps of the first release ([#58](https://github.com/tenavu/tenavu-logger/issues/58)) ([98d22f3](https://github.com/tenavu/tenavu-logger/commit/98d22f32bfab9d9a4949d12c65e7e95681d32882))
* the README after the masking floor of the contract ([#23](https://github.com/tenavu/tenavu-logger/issues/23)) ([e0fff24](https://github.com/tenavu/tenavu-logger/commit/e0fff24c7ec122e7b81e5025f3cafb36cbb36d70))
* the release setup as it stands, and how to read the vault safely ([#31](https://github.com/tenavu/tenavu-logger/issues/31)) ([b456d98](https://github.com/tenavu/tenavu-logger/commit/b456d985854b73aba0b42d10f45effbb5386bf27))
* what the three connectors add to a call ([#53](https://github.com/tenavu/tenavu-logger/issues/53)) ([46d82ad](https://github.com/tenavu/tenavu-logger/commit/46d82addc50663ceab45d1a2287e777ee0af5c61))
* what the three connectors add to a call on CloudHub 2.0 ([#55](https://github.com/tenavu/tenavu-logger/issues/55)) ([5075d66](https://github.com/tenavu/tenavu-logger/commit/5075d66bc86233b68a1c24ad9bdb1adc32f15744))
