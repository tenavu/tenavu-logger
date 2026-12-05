/*
 * A stand-in for the Web Service Consumer's SoapFaultException, which lives in the connector's
 * class loader: the scope finds it by class name and reads its code and subcode by getter name.
 * Its reason and detail are what the scope must never read.
 */
package org.mule.soap.api.exception;

import java.util.Optional;

import javax.xml.namespace.QName;

public class SoapFaultException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final QName faultCode;
  private final QName subCode;
  private final String detail;

  public SoapFaultException(QName faultCode, QName subCode, String reason, String detail) {
    super(reason);
    this.faultCode = faultCode;
    this.subCode = subCode;
    this.detail = detail;
  }

  public QName getFaultCode() {
    return faultCode;
  }

  public Optional<QName> getSubCode() {
    return Optional.ofNullable(subCode);
  }

  public String getReason() {
    return getMessage();
  }

  public String getDetail() {
    return detail;
  }
}
