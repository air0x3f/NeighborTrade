-- V17 运营复核，仅在本版隔离库只读执行。改为看板选中的北京时间日期。
SET @first = DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR) - INTERVAL 6 DAY;
SET @last = DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR);
SET @lo = TIMESTAMP(@first) - INTERVAL 8 HOUR;
SET @hi = TIMESTAMP(@last) + INTERVAL 16 HOUR;
-- 独立路径：将普通、组合和换物映射成有类型的主键，先按根再汇总。
WITH units AS (
 SELECT r.id,r.status,r.closed_at,r.created_at,r.buyer_id,r.accepted_at,
 COALESCE((SELECT CONCAT('B',i.bundle_id) FROM reservation_bundle_items i WHERE i.reservation_id=r.id),
 (SELECT CONCAT('X',x.proposal_id) FROM exchange_snapshots x WHERE x.leg_id=r.id LIMIT 1),
 (SELECT CONCAT('X',e.id) FROM exchange_proposals e WHERE r.id IN(e.first_reservation_id,e.second_reservation_id) LIMIT 1),
 CONCAT('R',r.id)) AS ref,
 IF(s.intent_type='SALE',COALESCE((SELECT MAX(n.final_price) FROM negotiation_items n WHERE n.trade_leg=r.id),s.price),0) AS price
 FROM reservations r INNER JOIN reservation_snapshots s ON r.id=s.reservation_id
 WHERE (r.created_at>=@lo AND r.created_at<@hi) OR (r.closed_at>=@lo AND r.closed_at<@hi) OR (r.accepted_at>=@lo AND r.accepted_at<@hi)
), roots AS (
 SELECT ref,MAX(created_at>=@lo AND created_at<@hi) AS made,
 MAX(accepted_at>=@lo AND accepted_at<@hi) AS agreed,
 SUM(IF(status='COMPLETED' AND closed_at>=@lo AND closed_at<@hi,1,0)) AS pieces,
 MAX(status='CANCELLED' AND closed_at>=@lo AND closed_at<@hi) AS revoked,
 SUM(IF(status='COMPLETED' AND closed_at>=@lo AND closed_at<@hi AND LEFT(ref,1)<>'X',price,0)) AS amt
 FROM units GROUP BY ref
)
SELECT COALESCE(SUM(made),0) reservations,COALESCE(SUM(agreed),0) accepted,COALESCE(SUM(pieces>0),0) completed,
 COALESCE(SUM(pieces),0) items,COALESCE(SUM(revoked),0) cancelled,COALESCE(SUM(amt),0) amount,
 COALESCE(SUM(pieces>0 AND LEFT(ref,1)='X'),0) swaps,
 (SELECT COUNT(DISTINCT buyer_id) FROM units WHERE created_at>=@lo AND created_at<@hi) activeBuyers,
 (SELECT COUNT(*) FROM users WHERE created_at>=@lo AND created_at<@hi) registrations,
 (SELECT COUNT(*) FROM products WHERE published_at>=@lo AND published_at<@hi) published,
 (SELECT COALESCE(SUM(views),0) FROM product_activity_daily WHERE activity_day BETWEEN @first AND @last) views,
 (SELECT COALESCE(SUM(additions),0) FROM product_activity_daily WHERE activity_day BETWEEN @first AND @last) favorites,
 (SELECT COUNT(*) FROM negotiations WHERE created>=@lo AND created<@hi) inquiryBase,
 (SELECT COUNT(*) FROM demands WHERE published>=@lo AND published<@hi) demandBase,
 (SELECT COUNT(DISTINCT reservation_id) FROM meet_proofs WHERE consumed>=@lo AND consumed<@hi) verified,
 (SELECT COUNT(*) FROM ops_reports WHERE created>=@lo AND created<@hi) reports,
 (SELECT ROUND(AVG(TIMESTAMPDIFF(SECOND,created,resolved))/60,2) FROM ops_reports WHERE created>=@lo AND created<@hi) minutes
FROM roots;
