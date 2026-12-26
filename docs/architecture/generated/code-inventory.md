# 真实源码盘点

自动生成；包占位不算已实现模块。路由为候选，正式覆盖依据运行时测试。

| 模块 | Java 文件数 |
|---|---|
| admin | 11 |
| assistant | 6 |
| chat | 8 |
| dispute | 15 |
| negotiation | 12 |
| notification | 11 |
| operations | 4 |
| product | 84 |
| reservation | 41 |
| review | 13 |
| user | 27 |

## 业务模块依赖

- admin → product
- admin → user
- chat → dispute
- chat → notification
- chat → product
- chat → user
- dispute → notification
- dispute → product
- dispute → reservation
- negotiation → chat
- negotiation → notification
- negotiation → product
- negotiation → reservation
- negotiation → user
- operations → assistant
- operations → chat
- operations → product
- product → notification
- product → user
- reservation → notification
- reservation → product
- reservation → user
- review → notification
- review → product
- review → reservation
- review → user
- user → notification

## 路由候选

| 方法 | 路由 | 源文件 |
|---|---|---|
| GET | /api/admin/ping | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminAccessController.java |
| POST | /api/admin/products/{productId}/force-delist | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminProductController.java |
| GET | /api/admin/users | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminUserController.java |
| POST | /api/admin/users/{id}/roles | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminUserController.java |
| GET | /api/admin/audit-logs | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminUserController.java |
| GET | /api/admin/calendars | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminUserController.java |
| POST | /api/admin/calendars/{year}/verify-source | backend\src\main\java\com\neighbortrade\module\admin\controller\AdminUserController.java |
| GET | /api/auditor/products/pending | backend\src\main\java\com\neighbortrade\module\admin\controller\AuditorProductController.java |
| GET | /api/auditor/products/{productId} | backend\src\main\java\com\neighbortrade\module\admin\controller\AuditorProductController.java |
| GET | /api/auditor/products/{productId}/images/{imageId}/content | backend\src\main\java\com\neighbortrade\module\admin\controller\AuditorProductController.java |
| POST | /api/auditor/products/{productId}/approve | backend\src\main\java\com\neighbortrade\module\admin\controller\AuditorProductController.java |
| POST | /api/auditor/products/{productId}/reject | backend\src\main\java\com\neighbortrade\module\admin\controller\AuditorProductController.java |
| GET | /api/admin/cancellation-reviews | backend\src\main\java\com\neighbortrade\module\admin\controller\CancellationReviewController.java |
| GET | /api/admin/cancellation-reviews/{id} | backend\src\main\java\com\neighbortrade\module\admin\controller\CancellationReviewController.java |
| GET | /api/assistant/status | backend\src\main\java\com\neighbortrade\module\assistant\AssistantController.java |
| POST | /api/assistant/chat | backend\src\main\java\com\neighbortrade\module\assistant\AssistantController.java |
| GET | /api/assistant/listing/status | backend\src\main\java\com\neighbortrade\module\assistant\ListingAdvisor.java |
| POST | /api/assistant/listing | backend\src\main\java\com\neighbortrade\module\assistant\ListingAdvisor.java |
| POST | /api/assistant/listing/draft | backend\src\main\java\com\neighbortrade\module\assistant\ListingAdvisor.java |
| POST | /api/chat/ticket | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/settings | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| PUT | /api/chat/settings | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/blocks | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| PUT | /api/chat/blocks/{peer} | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/unread | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/inbox | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/peers/{peer} | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| PUT | /api/chat/peers/{peer} | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| PUT | /api/chat/receipts | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| POST | /api/chat/read-all | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/peers/{peer}/messages | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| POST | /api/chat/peers/{peer}/messages | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| POST | /api/chat/peers/{peer}/images | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/images/{id} | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| PUT | /api/chat/peers/{peer}/recall/{seq} | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| GET | /api/chat/search | backend\src\main\java\com\neighbortrade\module\chat\ChatController.java |
| POST | /api/chat/reports | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/chat/reports | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| POST | /api/chat/reports/{id}/note | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/chat/admin/reports | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| PUT | /api/chat/admin/reports/{id} | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/chat/cases/{id} | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| POST | /api/chat/cases/{id} | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/chat/records | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/chat/records/{id}/image | backend\src\main\java\com\neighbortrade\module\chat\ChatSafetyController.java |
| GET | /api/cases | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/cases/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/cases | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/cases/{id}/statements | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/cases/{id}/evidences | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/cases/{id}/review-evidences | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/evidences/{id}/content | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/evidences/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/cases/{id}/contacts | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/cases/{id}/reservation-resolution | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/cases/{id}/decisions | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/governance-windows/{id}/extend | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/admin/cases/{id}/assignees | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/cases/{id}/assignment | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/cases/{id}/handover-reviews | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/appeals | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/appeals/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/decisions/{id}/appeals | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/appeals/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/appeals/{id}/reexaminations | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/reexaminations/{id}/kind | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/reexaminations/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/reexaminations/{id}/accept | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/reexaminations/{id}/replies | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/reexaminations/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/punishments | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/punishments/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/punishments | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/punishments/{id}/approval | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/punishments/{id}/pause-requests | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/punishment-pauses/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/association-cases | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/association-cases/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-cases | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/association-cases/{id}/statements | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/association-cases/{id}/evidences | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-cases/{id}/extend | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-cases/{id}/decision | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/association-cases/{id}/appeals | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/association-appeals/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-appeals/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/association-appeals/{id}/reexaminations | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/association-reexaminations/{id} | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-reexaminations/{id}/accept | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/association-reexaminations/{id}/replies | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| POST | /api/admin/association-reexaminations/{id}/review | backend\src\main\java\com\neighbortrade\module\dispute\controller\GovernanceController.java |
| GET | /api/demands | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| GET | /api/demands/{id} | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| GET | /api/demands/{id}/photo | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| GET | /api/demands/options | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| POST | /api/demands | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| POST | /api/demands/{id} | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| POST | /api/demands/responses/{id}/convert | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| GET | /api/demands/{id}/replies | backend\src\main\java\com\neighbortrade\module\negotiation\DemandController.java |
| GET | /api/negotiations/analytics | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| POST | /api/negotiations | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| POST | /api/negotiations/{id} | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/negotiations/{id} | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/negotiations | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/negotiations/prices/{item} | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/negotiations/pending | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/negotiations/prices/{item}/page | backend\src\main\java\com\neighbortrade\module\negotiation\NegotiationController.java |
| GET | /api/trading/{id} | backend\src\main\java\com\neighbortrade\module\negotiation\TradeReceiptController.java |
| GET | /api/trading/{id}/receipt.pdf | backend\src\main\java\com\neighbortrade\module\negotiation\TradeReceiptController.java |
| GET | /api/my/notifications/unread-count | backend\src\main\java\com\neighbortrade\module\notification\controller\NotificationController.java |
| POST | /api/my/notifications/{id}/read | backend\src\main\java\com\neighbortrade\module\notification\controller\NotificationController.java |
| GET | /api/my/notifications | backend\src\main\java\com\neighbortrade\module\notification\controller\NotificationController.java |
| GET | /api/ops/feed | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/contents | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/categories | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/reports | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| POST | /api/ops/commands | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/queue | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/health | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/board | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| POST | /api/ops/exports | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/ops/exports/{ticket} | backend\src\main\java\com\neighbortrade\module\operations\OperationsController.java |
| GET | /api/categories/tree | backend\src\main\java\com\neighbortrade\module\product\controller\CategoryController.java |
| GET | /api/my/products/{productId} | backend\src\main\java\com\neighbortrade\module\product\controller\MyProductController.java |
| GET | /api/my/products | backend\src\main\java\com\neighbortrade\module\product\controller\MyProductController.java |
| GET | /api/my/price-guide | backend\src\main\java\com\neighbortrade\module\product\controller\PriceGuideController.java |
| GET | /api/products/{productId}/images/{imageId} | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageController.java |
| POST | /api/my/products/{productId}/images | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| GET | /api/my/products/{productId}/images/{imageId}/content | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| GET | /api/my/products/{productId}/images | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| PUT | /api/my/products/{productId}/images/order | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| PUT | /api/my/products/{productId}/images/{imageId}/cover | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| DELETE | /api/my/products/{productId}/images/{imageId} | backend\src\main\java\com\neighbortrade\module\product\controller\ProductImageManagementController.java |
| POST | /api/products | backend\src\main\java\com\neighbortrade\module\product\controller\ProductManagementController.java |
| PUT | /api/products/{productId} | backend\src\main\java\com\neighbortrade\module\product\controller\ProductManagementController.java |
| GET | /api/products | backend\src\main\java\com\neighbortrade\module\product\controller\PublicProductController.java |
| GET | /api/products/{productId} | backend\src\main\java\com\neighbortrade\module\product\controller\PublicProductController.java |
| POST | /api/my/products/{productId}/submit-audit | backend\src\main\java\com\neighbortrade\module\product\controller\SellerProductWorkflowController.java |
| GET | /api/my/products/{productId}/audit-history | backend\src\main\java\com\neighbortrade\module\product\controller\SellerProductWorkflowController.java |
| POST | /api/my/products/{productId}/list | backend\src\main\java\com\neighbortrade\module\product\controller\SellerProductWorkflowController.java |
| POST | /api/my/products/{productId}/delist | backend\src\main\java\com\neighbortrade\module\product\controller\SellerProductWorkflowController.java |
| POST | /api/my/avatars | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| DELETE | /api/my/avatars | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| GET | /api/my/avatars | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| GET | /api/moderation/avatars | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| PUT | /api/moderation/avatars/{id} | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| GET | /api/people/{owner}/avatar/{id} | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| GET | /api/avatars/{owner}/pending/{id} | backend\src\main\java\com\neighbortrade\module\product\engagement\AvatarController.java |
| GET | /api/my/community | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| PUT | /api/my/community | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| PUT | /api/my/community/following/{target} | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| DELETE | /api/my/community/following/{target} | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| POST | /api/my/community/unfollow | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| PUT | /api/my/community/following/{target}/alerts | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| GET | /api/my/community/feed | backend\src\main\java\com\neighbortrade\module\product\engagement\CommunityController.java |
| GET | /api/products/engagement | backend\src\main\java\com\neighbortrade\module\product\engagement\DiscoveryController.java |
| POST | /api/products/{productId}/views | backend\src\main\java\com\neighbortrade\module\product\engagement\DiscoveryController.java |
| GET | /api/products/hot | backend\src\main\java\com\neighbortrade\module\product\engagement\DiscoveryController.java |
| GET | /api/products/suggest | backend\src\main\java\com\neighbortrade\module\product\engagement\DiscoveryController.java |
| GET | /api/products/{productId}/similar | backend\src\main\java\com\neighbortrade\module\product\engagement\DiscoveryController.java |
| PUT | /api/my/favorites/{productId} | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| PUT | /api/my/favorites/{productId}/alert | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/favorites | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/footprints | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| POST | /api/my/favorites/remove | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| POST | /api/my/footprints/remove | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| DELETE | /api/my/footprints | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/footprints/privacy | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| PUT | /api/my/footprints/privacy | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/searches | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| POST | /api/my/searches | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| POST | /api/my/searches/remove | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| DELETE | /api/my/searches | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/analytics | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/my/analytics/items | backend\src\main\java\com\neighbortrade\module\product\engagement\EngagementController.java |
| GET | /api/people/identities | backend\src\main\java\com\neighbortrade\module\product\engagement\PeopleController.java |
| GET | /api/people/{userId} | backend\src\main\java\com\neighbortrade\module\product\engagement\PeopleController.java |
| GET | /api/people/{userId}/members | backend\src\main\java\com\neighbortrade\module\product\engagement\PeopleController.java |
| GET | /api/people/{userId}/products | backend\src\main\java\com\neighbortrade\module\product\engagement\PeopleController.java |
| GET | /api/spaces | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| POST | /api/spaces | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| GET | /api/spaces/requests | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| POST | /api/spaces/{space}/membership | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| GET | /api/spaces/spots | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| POST | /api/spaces/spots | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| GET | /api/spaces/nearby | backend\src\main\java\com\neighbortrade\module\product\spaces\SpaceController.java |
| POST | /api/reservations/{reservationId}/cancellation-requests | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| GET | /api/reservations/{reservationId}/cancellation-requests | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| GET | /api/cancellation-requests/{id} | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| POST | /api/cancellation-requests/{id}/approve | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| POST | /api/cancellation-requests/{id}/reject | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| POST | /api/cancellation-requests/{id}/withdraw | backend\src\main\java\com\neighbortrade\module\reservation\controller\CancellationController.java |
| GET | /api/reservations/{reservationId}/completion-confirmations | backend\src\main\java\com\neighbortrade\module\reservation\controller\CompletionController.java |
| POST | /api/reservations/{reservationId}/completion-confirmations | backend\src\main\java\com\neighbortrade\module\reservation\controller\CompletionController.java |
| POST | /api/exchanges | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| GET | /api/my/exchanges | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| GET | /api/exchanges/{id} | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| POST | /api/exchanges/{id}/accept | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| POST | /api/exchanges/{id}/reject | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| POST | /api/exchanges/{id}/withdraw | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| GET | /api/reservations/{id}/exchange | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| GET | /api/exchanges/{id}/snapshots/{snapshot}/images/{image}/content | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| POST | /api/exchanges/sets | backend\src\main\java\com\neighbortrade\module\reservation\controller\ExchangeController.java |
| POST | /api/reservations | backend\src\main\java\com\neighbortrade\module\reservation\controller\ReservationController.java |
| GET | /api/reservations/{reservationId} | backend\src\main\java\com\neighbortrade\module\reservation\controller\ReservationController.java |
| GET | /api/reservations/{reservationId}/snapshot-images/{imageId}/content | backend\src\main\java\com\neighbortrade\module\reservation\controller\ReservationController.java |
| GET | /api/my/reservations | backend\src\main\java\com\neighbortrade\module\reservation\controller\ReservationController.java |
| POST | /api/reservations/{reservationId}/withdraw | backend\src\main\java\com\neighbortrade\module\reservation\controller\ReservationController.java |
| POST | /api/seller/reservations/{reservationId}/accept | backend\src\main\java\com\neighbortrade\module\reservation\controller\SellerReservationController.java |
| POST | /api/seller/reservations/{reservationId}/reject | backend\src\main\java\com\neighbortrade\module\reservation\controller\SellerReservationController.java |
| GET | /api/my/swaps/totals | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| GET | /api/my/swaps/stock | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| GET | /api/my/swaps/wish | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| POST | /api/my/swaps/wish | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| GET | /api/my/swaps | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| POST | /api/my/swaps/{key}/{action} | backend\src\main\java\com\neighbortrade\module\reservation\controller\SwapController.java |
| POST | /api/reservations/{reservationId}/trade-arrangements | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeArrangementController.java |
| GET | /api/reservations/{reservationId}/trade-arrangements | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeArrangementController.java |
| GET | /api/trade-arrangements/{id} | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeArrangementController.java |
| POST | /api/trade-arrangements/{id}/confirm | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeArrangementController.java |
| POST | /api/trade-arrangements/{id}/reject | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeArrangementController.java |
| POST | /api/products/{product}/waitlist | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/my/waitlist | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| POST | /api/my/waitlist/{entry}/withdraw | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| POST | /api/my/waitlist/{entry}/claim | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| POST | /api/reservation-bundles | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/products/{product}/bundle-options | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/reservations/{reservation}/bundle | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/my/handover-schedule | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/reservations/{reservation}/handover-events | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| POST | /api/reservations/{reservation}/handover-events | backend\src\main\java\com\neighbortrade\module\reservation\controller\TradeCoordinationController.java |
| GET | /api/my/meet/{root} | backend\src\main\java\com\neighbortrade\module\reservation\service\MeetController.java |
| POST | /api/my/meet/{root} | backend\src\main\java\com\neighbortrade\module\reservation\service\MeetController.java |
| GET | /api/people/{userId}/credit | backend\src\main\java\com\neighbortrade\module\review\community\PublicCreditController.java |
| GET | /api/people/{userId}/reviews | backend\src\main\java\com\neighbortrade\module\review\community\PublicCreditController.java |
| GET | /api/my/review-center | backend\src\main\java\com\neighbortrade\module\review\community\ReviewCenterController.java |
| POST | /api/reviews/{id}/reply | backend\src\main\java\com\neighbortrade\module\review\community\ReviewCenterController.java |
| POST | /api/reviews/{id}/addendum | backend\src\main\java\com\neighbortrade\module\review\community\ReviewCenterController.java |
| GET | /api/admin/reviews | backend\src\main\java\com\neighbortrade\module\review\community\ReviewCenterController.java |
| PUT | /api/admin/reviews/{id}/hide | backend\src\main\java\com\neighbortrade\module\review\community\ReviewCenterController.java |
| POST | /api/reservations/{reservationId}/reviews | backend\src\main\java\com\neighbortrade\module\review\controller\ReviewController.java |
| GET | /api/reservations/{reservationId}/reviews | backend\src\main\java\com\neighbortrade\module\review\controller\ReviewController.java |
| GET | /api/my/reviews | backend\src\main\java\com\neighbortrade\module\review\controller\ReviewController.java |
| GET | /api/users/{userId}/review-summary | backend\src\main\java\com\neighbortrade\module\review\controller\ReviewController.java |
| GET | /api/auth/access | backend\src\main\java\com\neighbortrade\module\user\controller\AuthController.java |
| POST | /api/auth/register | backend\src\main\java\com\neighbortrade\module\user\controller\AuthController.java |
| POST | /api/auth/login | backend\src\main\java\com\neighbortrade\module\user\controller\AuthController.java |
| GET | /api/auth/me | backend\src\main\java\com\neighbortrade\module\user\controller\AuthController.java |
| GET | /api/auth/credit | backend\src\main\java\com\neighbortrade\module\user\controller\CreditController.java |
| GET | /api/auth/profile | backend\src\main\java\com\neighbortrade\module\user\controller\ProfileController.java |
| PUT | /api/auth/profile | backend\src\main\java\com\neighbortrade\module\user\controller\ProfileController.java |
| GET | /api/safety/privacy | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| POST | /api/safety/privacy | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| POST | /api/safety/minimize | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| POST | /api/safety/export | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| GET | /api/safety/closure | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| POST | /api/safety/closure/{action} | backend\src\main\java\com\neighbortrade\module\user\safety\PrivacyController.java |
| GET | /api/safety/risks | backend\src\main\java\com\neighbortrade\module\user\safety\RiskController.java |
| POST | /api/safety/risks/check | backend\src\main\java\com\neighbortrade\module\user\safety\RiskController.java |
| POST | /api/safety/risks/{id} | backend\src\main\java\com\neighbortrade\module\user\safety\RiskController.java |
| GET | /api/safety | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/safety/reauth | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/safety/logout | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/safety/revoke | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/safety/password | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/safety/verify | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |
| POST | /api/recovery/request | backend\src\main\java\com\neighbortrade\module\user\safety\SafetyController.java |

## 需要处理的问题

未检测到循环依赖或 Controller/Repository 越层导入；这不替代运行时与业务规则验证。
