// 文件职责：商品目录模块的 API 封装，调用后端品牌、商品与商品事实相关接口。
// 主要内容：导出 Page 分页类型及 Brand/Product/ProductFact 等接口定义，catalogApi 提供品牌与商品的增删改查、商品事实的查询/新增/确认。
import { http } from './http'

export interface Page<T> {
  items: T[]
  page: number
  pageSize: number
  total: number
}

export interface Brand {
  id: string
  name: string
  description: string | null
  positioning: string | null
  tone: string | null
  visualGuidelines: string | null
  status: 'ACTIVE' | 'INACTIVE'
  updatedAt: string
}

export interface BrandInput {
  name: string
  description: string
  positioning: string
  tone: string
  visualGuidelines: string
  status: 'ACTIVE' | 'INACTIVE'
}

export interface Product {
  id: string
  name: string
  brandId: string | null
  brandName: string
  category: string | null
  imageUrl: string | null
  status: 'ACTIVE' | 'INACTIVE'
  demo: boolean
  confirmedFactCount: number
  updatedAt: string
}

export interface ProductInput {
  name: string
  brandId: string | null
  category: string
  imageUrl: string
  status: 'ACTIVE' | 'INACTIVE'
  demo: boolean
}

export type FactSource = 'USER_CONFIRMED' | 'IMAGE_OBSERVED' | 'AI_INFERRED'

export interface ProductFact {
  id: number
  productId: string
  name: string
  value: string
  sourceType: FactSource
  confirmed: boolean
  sourceNote: string | null
  updatedAt: string
}

export interface ProductFactInput {
  name: string
  value: string
  sourceType: FactSource
  sourceNote: string
}

export const catalogApi = {
  async listBrands(params: { keyword?: string; status?: string; page?: number; pageSize?: number } = {}) {
    const response = await http.get<Page<Brand>>('/v1/brands', { params })
    return response.data
  },
  async saveBrand(id: string | null, payload: BrandInput) {
    const response = id
      ? await http.put<Brand>(`/v1/brands/${encodeURIComponent(id)}`, payload)
      : await http.post<Brand>('/v1/brands', payload)
    return response.data
  },
  async listProducts(params: { keyword?: string; brandId?: string; status?: string; page?: number; pageSize?: number } = {}) {
    const response = await http.get<Page<Product>>('/v1/management/products', { params })
    return response.data
  },
  async saveProduct(id: string | null, payload: ProductInput & { removeImageAssetId?: string }) {
    const response = id
      ? await http.put<Product>(`/v1/management/products/${encodeURIComponent(id)}`, payload)
      : await http.post<Product>('/v1/management/products', payload)
    return response.data
  },
  async listFacts(productId: string) {
    const response = await http.get<ProductFact[]>(`/v1/products/${encodeURIComponent(productId)}/facts`)
    return response.data
  },
  async addFact(productId: string, payload: ProductFactInput) {
    const response = await http.post<ProductFact>(`/v1/products/${encodeURIComponent(productId)}/facts`, payload)
    return response.data
  },
  async confirmFact(factId: number, confirmed: boolean) {
    const response = await http.patch<ProductFact>(`/v1/product-facts/${factId}/confirmation`, { confirmed })
    return response.data
  },
}
