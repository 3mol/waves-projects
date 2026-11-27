import { z } from "zod"

export const AuthUserSchema = z
  .object({
    userCode: z.string(),
    username: z.string(),
    displayName: z.string(),
    roles: z.array(z.string()),
    permissions: z.array(z.string()),
  })
  .strict()

export type AuthUser = z.infer<typeof AuthUserSchema>

export const LoginResponseSchema = z
  .object({
    token: z.string(),
    expiresIn: z.number(),
    user: AuthUserSchema,
  })
  .strict()

export type LoginResponse = z.infer<typeof LoginResponseSchema>

export const LoginFormSchema = z.object({
  username: z.string().trim().min(1, "请输入用户名"),
  password: z.string().min(1, "请输入密码"),
})

export const ChangePasswordSchema = z
  .object({
    oldPassword: z.string().min(1, "请输入原密码"),
    newPassword: z.string().min(6, "新密码至少需要 6 位").max(128, "新密码不能超过 128 位"),
    confirmPassword: z.string().min(1, "请再次输入新密码"),
  })
  .refine((v) => v.newPassword === v.confirmPassword, {
    message: "两次输入的新密码不一致",
    path: ["confirmPassword"],
  })
