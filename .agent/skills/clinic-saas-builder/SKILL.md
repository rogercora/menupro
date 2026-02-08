---
name: clinic-saas-builder
description: Blueprint for building multi-tenant SaaS applications for clinics and service businesses. Based on DrEasy architecture - includes pricing intelligence, margin analysis, appointment scheduling, and financial management patterns.
---

# Clinic SaaS Builder

**Purpose:** Replicate the DrEasy architecture to build SaaS platforms for clinics, consultancies, and service-based businesses with pricing intelligence, margin analysis, and operational management.

---

## 🎯 When to Use This Skill

Use this skill when building:
- **Clinic/Healthcare SaaS** (dental, medical, veterinary)
- **Service Business Platforms** (salons, consulting, fitness)
- **Appointment-based Businesses** with complex pricing
- **Multi-tenant B2B SaaS** requiring tenant isolation

**Core Features Pattern:**
1. Multi-tenant architecture with RLS
2. Appointment/scheduling system
3. Service catalog + pricing
4. Financial intelligence (margins, benchmarks)
5. RBAC with clinic-specific permissions

---

## 🏗️ Architecture Foundations

### Tech Stack (2025 Modern)

```yaml
Framework: Next.js 16+ (App Router, Turbopack)
Language: TypeScript (strict mode)
Database: PostgreSQL 17+
ORM: Prisma 7 (Type Safety + Performance)
Auth: NextAuth.js v5
Styling: Tailwind CSS v4 + shadcn/ui
Deployment: Vercel (Edge + Serverless)
```

### Project Structure

```
app/
├── (app)/               # Authenticated app routes
│   ├── dashboard/
│   ├── appointments/
│   ├── patients/
│   ├── financeiro/      # Financial module
│   │   └── custos/      # Procedure costs (split-screen UX)
│   ├── pricing/         # Pricing intelligence
│   └── settings/
├── api/                 # API routes
│   ├── auth/
│   ├── services/
│   ├── pricing/
│   │   ├── expenses/
│   │   ├── margins/
│   │   └── procedure-costs/
│   └── [feature]/
├── layout.tsx           # Root layout + Providers
└── providers.tsx        # SessionProvider, etc.

components/
├── layout/
│   └── sidebar.tsx      # Expandable menu with subItems
├── ui/                  # shadcn/ui components
└── [feature]/           # Feature-specific components
    ├── margin-calculator.tsx
    └── costs-manager.tsx

lib/
├── auth/
│   └── auth-options.ts  # NextAuth config
├── prisma.ts            # Prisma singleton
└── utils.ts

prisma/
├── schema.prisma        # Data models
└── migrations/
```

---

## 🗄️ Multi-Tenant Database Design (Prisma 7)

### Core Tenant Model

```prisma
generator client {
  provider = "prisma-client-js"
}

datasource db {
  provider = "postgresql"
  url      = env("DATABASE_URL")
}

// Root tenant model
model Tenant {
  id        String   @id @default(cuid())
  name      String
  slug      String   @unique
  createdAt DateTime @default(now())
  active    Boolean  @default(true)

  // Relations
  users              User[]
  services           Service[]
  appointments       Appointment[]
  patients           Patient[]
  clinicExpenses     ClinicExpense[]
  procedureCosts     ProcedureCost[]
  // ... other tenant-scoped models
}

// User model with tenant relationship
model User {
  id         String   @id @default(cuid())
  tenantId   String
  tenant     Tenant   @relation(fields: [tenantId], references: [id])
  
  name       String
  email      String   @unique
  password   String
  
  roleId     String
  role       Role     @relation(fields: [roleId], references: [id])
  
  createdAt  DateTime @default(now())
  active     Boolean  @default(true)

  @@index([tenantId])
  @@index([email])
}

// RBAC
model Role {
  id          String       @id @default(cuid())
  name        String       @unique // clinic_admin, dentist, receptionist
  permissions Permission[]
  users       User[]
}

model Permission {
  id       String @id @default(cuid())
  resource String // patients, calendar, financial
  action   String // read, write, delete
  roleId   String
  role     Role   @relation(fields: [roleId], references: [id])

  @@unique([resource, action, roleId])
}
```

### Service Catalog + Pricing

```prisma
model Service {
  id              String   @id @default(cuid())
  tenantId        String
  tenant          Tenant   @relation(fields: [tenantId], references: [id])
  
  name            String
  description     String?
  price           Decimal  @db.Decimal(10, 2)
  duration        Int      // minutes
  active          Boolean  @default(true)
  
  procedureCost   ProcedureCost?
  
  createdAt       DateTime @default(now())
  updatedAt       DateTime @updatedAt

  @@index([tenantId])
}

// Detailed cost tracking (Dual Margin Pattern)
model ProcedureCost {
  id               String   @id @default(cuid())
  tenantId         String
  
  serviceId        String   @unique
  service          Service  @relation(fields: [serviceId], references: [id])
  
  // Cost components
  materialCost     Decimal  @default(0) @db.Decimal(10, 2)
  overheadCost     Decimal  @default(0) @db.Decimal(10, 2)
  
  // Labor cost configuration (owner vs contractor)
  laborCostType    String   @default("owner") // owner | contractor_fixed | contractor_percentage
  laborCostValue   Decimal  @default(0) @db.Decimal(10, 2)
  
  updatedAt        DateTime @updatedAt

  @@index([tenantId])
}
```

### Financial Intelligence

```prisma
// Fixed expenses for overhead calculation
model ClinicExpense {
  id          String   @id @default(cuid())
  tenantId    String
  tenant      Tenant   @relation(fields: [tenantId], references: [id])
  
  name        String
  amount      Decimal  @db.Decimal(10, 2)
  category    String   // rent, utilities, salaries, etc.
  recurrence  String   @default("monthly")
  active      Boolean  @default(true)
  
  createdAt   DateTime @default(now())

  @@index([tenantId])
}

// Market benchmark (aggregated, anonymous)
model BenchmarkData {
  id              String   @id @default(cuid())
  
  // Geographic aggregation (minimum 5 clinics)
  state           String
  city            String
  
  // Service aggregation
  serviceName     String
  avgPrice        Decimal  @db.Decimal(10, 2)
  minPrice        Decimal  @db.Decimal(10, 2)
  maxPrice        Decimal  @db.Decimal(10, 2)
  sampleSize      Int
  
  lastUpdated     DateTime @updatedAt

  @@unique([state, city, serviceName])
  @@index([state, city])
}
```

---

## 🔐 Authentication & Authorization Pattern

### NextAuth.js v5 Configuration

```typescript
// lib/auth/auth-options.ts
import { AuthOptions } from "next-auth"
import CredentialsProvider from "next-auth/providers/credentials"
import { prisma } from "@/lib/prisma"
import bcrypt from "bcryptjs"

export const authOptions: AuthOptions = {
  providers: [
    CredentialsProvider({
      credentials: {
        email: { type: "email" },
        password: { type: "password" }
      },
      async authorize(credentials) {
        const user = await prisma.user.findUnique({
          where: { email: credentials.email },
          include: {
            tenant: true,
            role: { include: { permissions: true } }
          }
        })

        if (!user || !user.active) return null
        
        const isValid = await bcrypt.compare(
          credentials.password,
          user.password
        )
        
        if (!isValid) return null

        return {
          id: user.id,
          name: user.name,
          email: user.email,
          tenantId: user.tenantId,
          tenantName: user.tenant.name,
          roleName: user.role.name,
          permissions: user.role.permissions.map(
            p => `${p.resource}:${p.action}`
          )
        }
      }
    })
  ],
  callbacks: {
    async jwt({ token, user }) {
      if (user) {
        token.tenantId = user.tenantId
        token.roleName = user.roleName
        token.permissions = user.permissions
      }
      return token
    },
    async session({ session, token }) {
      session.user.tenantId = token.tenantId
      session.user.roleName = token.roleName
      session.user.permissions = token.permissions
      return session
    }
  },
  pages: {
    signIn: "/login"
  }
}
```

### API Route Protection Pattern

```typescript
// app/api/[feature]/route.ts
import { getServerSession } from "next-auth"
import { authOptions } from "@/lib/auth/auth-options"
import { prisma } from "@/lib/prisma"

export async function GET(req: Request) {
  // 1. Authenticate
  const session = await getServerSession(authOptions)
  if (!session?.user?.tenantId) {
    return Response.json({ error: "Unauthorized" }, { status: 401 })
  }

  // 2. Authorize (check permission)
  if (!session.user.permissions?.includes("resource:read")) {
    return Response.json({ error: "Forbidden" }, { status: 403 })
  }

  // 3. Query with tenant isolation
  const data = await prisma.model.findMany({
    where: {
      tenantId: session.user.tenantId // ALWAYS filter by tenant
    }
  })

  return Response.json({ data })
}
```

---

## 💰 Pricing Intelligence Module (Core Pattern)

### 1. Margin Calculator (Dual Margin Analysis)

**Concept:** Calculate TWO margins per procedure:
- **Owner Margin:** Profit if owner executes (no labor cost)
- **Contractor Margin:** Profit if delegated to contractor (with commission)

**API Implementation:**

```typescript
// app/api/pricing/margins/route.ts
export async function GET(req: Request) {
  const session = await getServerSession(authOptions)
  
  // 1. Calculate hourly overhead rate
  const expenses = await prisma.clinicExpense.findMany({
    where: { tenantId: session.user.tenantId, active: true }
  })
  const totalMonthly = expenses.reduce((acc, e) => acc + Number(e.amount), 0)
  const hourlyRate = totalMonthly / 160 // 160h/month

  // 2. Get services with costs
  const services = await prisma.service.findMany({
    where: { tenantId: session.user.tenantId },
    include: { procedureCost: true }
  })

  // 3. Calculate dual margins
  const margins = services.map(service => {
    const price = Number(service.price)
    const durationHours = service.duration / 60
    
    const materialCost = Number(service.procedureCost?.materialCost) || 0
    const overheadCost = hourlyRate * durationHours
    
    // Calculate contractor labor cost
    const laborType = service.procedureCost?.laborCostType || 'owner'
    const laborValue = Number(service.procedureCost?.laborCostValue) || 0
    
    let contractorLaborCost = 0
    if (laborType === 'contractor_percentage') {
      contractorLaborCost = (price * laborValue) / 100
    } else if (laborType === 'contractor_fixed') {
      contractorLaborCost = laborValue
    }

    // Owner margin (no labor cost)
    const ownerTotalCost = materialCost + overheadCost
    const ownerMargin = price - ownerTotalCost
    const ownerMarginPercent = (ownerMargin / price) * 100

    // Contractor margin (with labor cost)
    const contractorTotalCost = materialCost + contractorLaborCost + overheadCost
    const contractorMargin = price - contractorTotalCost
    const contractorMarginPercent = (contractorMargin / price) * 100

    return {
      serviceId: service.id,
      serviceName: service.name,
      price,
      owner: {
        margin: ownerMargin,
        marginPercent: ownerMarginPercent
      },
      contractor: {
        margin: contractorMargin,
        marginPercent: contractorMarginPercent,
        laborCostType: laborType
      }
    }
  })

  return Response.json({ hourlyRate, margins })
}
```

### 2. Market Benchmark (Privacy-First)

**Aggregation Rules:**
- Minimum 5 clinics per city/service before showing data
- No individual clinic identification
- State + City + Service Name aggregation
- Weekly batch job updates

---

## 🎨 UX Patterns (Proven in DrEasy)

### Split-Screen Pattern (List + Form)

**Use Case:** Managing multiple items with detailed configuration

**Implementation:** `/financeiro/custos` (Procedure Costs)

```tsx
<div className="grid gap-6 md:grid-cols-[400px_1fr]">
  {/* LEFT PANEL - List with status badges */}
  <Card>
    <CardHeader>
      <CardTitle>📋 Procedimentos</CardTitle>
      <CardDescription>
        {configured}/{total} configurados
      </CardDescription>
    </CardHeader>
    <CardContent>
      <div className="space-y-2 max-h-[600px] overflow-y-auto">
        {items.map(item => (
          <button
            onClick={() => selectItem(item.id)}
            className={isSelected ? 'border-blue-500 bg-blue-50' : ''}
          >
            <Badge variant={isConfigured ? "default" : "outline"}>
              {isConfigured ? "✅ OK" : "⚠️ Pendente"}
            </Badge>
            {item.name}
          </button>
        ))}
      </div>
    </CardContent>
  </Card>

  {/* RIGHT PANEL - Form (only shows when item selected) */}
  {!selectedItem ? (
    <EmptyState message="Selecione um procedimento" />
  ) : (
    <Form onSave={handleSave} />
  )}
</div>
```

**Benefits:**
✅ Visual overview of completion status
✅ Quick navigation between items
✅ Real-time updates after save
✅ Mobile-friendly (stacks vertically)

### Expandable Sidebar with SubItems

```tsx
// components/layout/sidebar.tsx
const menuItems = [
  {
    title: "Financeiro",
    href: "/financial",
    icon: DollarSign,
    subItems: [
      { title: "Visão Geral", href: "/financial" },
      { title: "Custos por Procedimento", href: "/financeiro/custos" }
    ]
  }
]

// State for expansion
const [expandedMenus, setExpandedMenus] = useState<string[]>([])

// Render with ChevronDown
{hasSubItems ? (
  <button onClick={toggleExpand}>
    {item.title}
    <ChevronDown className={isExpanded ? "rotate-180" : ""} />
  </button>
) : (
  <Link href={item.href}>{item.title}</Link>
)}

{isExpanded && item.subItems.map(sub => (
  <Link href={sub.href}>{sub.title}</Link>
))}
```

---

## 📊 Component Patterns

### Margin Calculator Display (4 Columns)

```tsx
<Table>
  <TableHeader>
    <TableRow>
      <TableHead>Procedimento</TableHead>
      <TableHead>Preço</TableHead>
      <TableHead>
        <User /> Margem (Você)
      </TableHead>
      <TableHead>
        <Users /> Margem (Profissional)
      </TableHead>
    </TableRow>
  </TableHeader>
  <TableBody>
    {margins.map(item => (
      <TableRow>
        <TableCell>{item.name}</TableCell>
        <TableCell>R$ {item.price}</TableCell>
        <TableCell>
          <span className={getMarginColor(item.owner.marginPercent)}>
            {item.owner.marginPercent.toFixed(1)}%
          </span>
          <span className="text-xs">R$ {item.owner.margin}</span>
        </TableCell>
        <TableCell>
          <span className={getMarginColor(item.contractor.marginPercent)}>
            {item.contractor.marginPercent.toFixed(1)}%
          </span>
        </TableCell>
      </TableRow>
    ))}
  </TableBody>
</Table>
```

### Status Badge Pattern

```tsx
const getBadgeVariant = (status: string) => {
  const variants = {
    configured: "bg-green-100 text-green-700 border-green-200",
    pending: "bg-orange-50 text-orange-700 border-orange-200",
    inactive: "bg-gray-50 text-gray-700 border-gray-200"
  }
  return variants[status]
}

<Badge className={getBadgeVariant(item.status)}>
  {status === 'configured' ? <CheckCircle2 /> : <AlertCircle />}
  {label}
</Badge>
```

---

## 🚀 Deployment & Environment

### Vercel Configuration

```json
// vercel.json
{
  "buildCommand": "prisma generate && next build",
  "framework": "nextjs",
  "regions": ["gru1"]
}
```

### Environment Variables

```bash
# Database
DATABASE_URL="postgresql://..."

# Auth
NEXTAUTH_URL="https://yourdomain.com"
NEXTAUTH_SECRET="..."

# Optional: Feature flags
NEXT_PUBLIC_ENABLE_BENCHMARK="true"
```

---

## 🎓 Decision-Making Principles

### 1. Always Multi-Tenant First
- Every query filters by `tenantId`
- Session includes `tenantId`
- Never expose cross-tenant data

### 2. Privacy in Benchmarks
- Aggregate minimum 5 data points
- No individual identification
- Geographic + Service grouping

### 3. Dual Margin Analysis
- Owner vs. Contractor always calculated
- Strategic decision support (not prescriptive)
- Real-time margin preview

### 4. UX for Business Users
- Split-screen for complex configs
- Status badges for completion tracking
- Expandable menus for feature grouping
- Empty states with clear CTAs

### 5. Type Safety (Prisma 7)
- Strict TypeScript mode
- Prisma Client v7 type safety
- No `any` types in production code

---

## 📋 Implementation Checklist

When starting a new clinic SaaS:

### Phase 1: Foundation
- [ ] Initialize Next.js 16 + TypeScript
- [ ] Setup Prisma 7 + PostgreSQL
- [ ] Configure NextAuth.js v5
- [ ] Create Tenant + User + Role models
- [ ] Implement RBAC middleware

### Phase 2: Core Features
- [ ] Service catalog (CRUD)
- [ ] Appointment scheduling
- [ ] Patient management
- [ ] Basic settings

### Phase 3: Financial Intelligence
- [ ] Clinic expenses tracker
- [ ] Hourly overhead calculation
- [ ] Procedure cost configuration (split-screen UX)
- [ ] Dual margin calculator
- [ ] Benchmark data collection

### Phase 4: Polish
- [ ] Expandable sidebar menus
- [ ] Status badges throughout
- [ ] Empty states + loading states
- [ ] Mobile responsiveness
- [ ] Performance optimization

---

## 🔄 Common Adaptations

### For Salons/Beauty:
- Services → Treatments
- Procedures → Services
- Dentist → Stylist/Technician

### For Consulting:
- Services → Projects/Packages
- Appointments → Meetings/Sessions
- Patient → Client

### For Fitness/Gyms:
- Services → Classes/Plans
- Appointments → Class Bookings
- Patient → Member

---

## 🎯 Success Metrics

- **Multi-tenant isolation:** Zero cross-tenant leaks
- **Margin accuracy:** ±2% of manual calculation
- **Benchmark privacy:** Never <5 clinics aggregated
- **UX completion:** >80% users configure costs within first week
- **Performance:** <200ms API response (p95)

---

**Last Updated:** January 2026 (Prisma 7, Next.js 16)
**Based on:** DrEasy Production Implementation
