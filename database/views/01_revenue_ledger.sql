SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO
CREATE OR ALTER VIEW dbo.RevenueLedger AS
SELECT PaymentId, BookingId, TransactionUtc, PaymentType,
       amounts.grossRevenue, amounts.refundAmount,
       amounts.grossRevenue - amounts.refundAmount AS netRevenue
FROM dbo.Payments
CROSS APPLY (VALUES (
    CAST(CASE WHEN PaymentType = 'PAYMENT' THEN Amount ELSE 0 END AS decimal(38,0)),
    CAST(CASE WHEN PaymentType = 'REFUND' THEN Amount ELSE 0 END AS decimal(38,0))
)) AS amounts(grossRevenue, refundAmount)
WHERE PaymentStatus = 'SUCCESS';
GO
