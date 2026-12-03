/* 已经做出真实页面的路由名（“端-页面标识”，见 frontend/src/router/routes.ts）。
 * 端到端用例对着前端的开发服务器跑，后端应用没有起：这些页面发出的请求走前端的 mock
 * （开发服务器的 VITE_MOCK 取这份清单，见 playwright.config.ts）。
 * 还是占位视图的页面不发请求，不用登记。一个页面做出来以后把它的路由名加在这里，
 * 否则外壳用例（逐个菜单点开、逐个角色打开）走到它时会因为请求失败而不通过。 */
export const MOCK_PAGES: string[] = ['admin-master-region', 'admin-enterprises', 'admin-master-category', 'admin-qualification-review', 'downstream-api-access', 'admin-privacy-params', 'admin-ns-downstream', 'downstream-visibility', 'downstream-upload-rules']
