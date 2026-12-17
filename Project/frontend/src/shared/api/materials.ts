// 文件职责：素材管理模块的 API 封装，调用后端 /api/v1/materials 接口。
// 主要内容：导出 Asset、AssetPage 类型与 materialsApi（素材列表、multipart 上传、更新、删除）。
import { http } from './http'
export interface Asset { published:boolean; editable:boolean; assetId:string; name:string; mediaType:string; mimeType:string; fileUrl:string; fileSize:number; tags:string; productId:string|null; campaignId:string|null; status:string; createdAt:string }
export interface AssetPage { items:Asset[]; page:number; pageSize:number; total:number }
export const materialsApi={
 async list(params:{keyword?:string;status?:string;productId?:string;page?:number;pageSize?:number}={}){return (await http.get<AssetPage>('/v1/materials',{params})).data},
 async upload(file:File,name:string,productId?:string,campaignId?:string,workflowInput=false){const body=new FormData();body.append('file',file);if(workflowInput)body.append('workflowInput','true');body.append('name',name);if(productId)body.append('productId',productId);if(campaignId)body.append('campaignId',campaignId);return (await http.post<Asset>('/v1/materials',body,{headers:{'Content-Type':'multipart/form-data'}})).data},
 async update(asset:Asset){await http.put(`/v1/materials/${asset.assetId}`,{name:asset.name,tags:asset.tags,productId:asset.productId,campaignId:asset.campaignId,status:asset.status})},
 async delete(id:string){await http.delete(`/v1/materials/${id}`)},
}
